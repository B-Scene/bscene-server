package com.umc.bscene.domain.oauth.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.umc.bscene.domain.auth.dto.auth.request.TermAgreementRequest;
import com.umc.bscene.domain.auth.dto.auth.response.LoginUserResponse;
import com.umc.bscene.domain.auth.dto.auth.response.TokenResponse;
import com.umc.bscene.domain.auth.entity.term.Terms;
import com.umc.bscene.domain.auth.entity.term.UserTerms;
import com.umc.bscene.domain.auth.enums.code.AuthErrorCode;
import com.umc.bscene.domain.auth.enums.term.TermsType;
import com.umc.bscene.domain.auth.exception.auth.AuthException;
import com.umc.bscene.domain.auth.repository.term.TermsRepository;
import com.umc.bscene.domain.auth.repository.term.UserTermsRepository;
import com.umc.bscene.domain.oauth.dto.request.OauthSignupRequest;
import com.umc.bscene.domain.oauth.dto.response.OauthLoginResponse;
import com.umc.bscene.domain.oauth.entity.OauthAccount;
import com.umc.bscene.domain.oauth.enums.SocialProvider;
import com.umc.bscene.domain.oauth.exception.OauthException;
import com.umc.bscene.domain.oauth.repository.OauthAccountRepository;
import com.umc.bscene.domain.oauth.response.code.OauthErrorCode;
import com.umc.bscene.domain.oauth.verifier.VerifiedSocialIdentity;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.domain.user.enums.UserStatus;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.global.security.dto.response.OAuthResponse;
import com.umc.bscene.global.security.entity.AuthMember;
import com.umc.bscene.global.security.entity.OAuthMember;
import com.umc.bscene.global.security.util.JwtUtil;
import com.umc.bscene.global.util.SuccessEventLog;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OauthService {

    // 일회성 교환 코드 Redis 키 프리픽스 / TTL (짧게 — 리다이렉트 직후 바로 교환)
    private static final String EXCHANGE_KEY_PREFIX = "oauth:exchange:";
    private static final long EXCHANGE_CODE_TTL_SECONDS = 60L;

    // 가입 가능 최소 나이(만). 나이는 서버 시간대와 무관하게 한국 날짜 기준으로 계산한다
    private static final int MINIMUM_SIGNUP_AGE = 14;
    private static final ZoneId SERVICE_ZONE = ZoneId.of("Asia/Seoul");

    private final UserRepository userRepository;
    private final OauthAccountRepository oauthAccountRepository;
    private final UserTermsRepository userTermsRepository;
    private final TermsRepository termsRepository;
    private final StringRedisTemplate stringRedisTemplate;
    private final JwtUtil jwtUtil;
    private final ObjectProvider<AppleCredentialService> appleCredentials;
    private final ObjectMapper objectMapper = new ObjectMapper();

    // 웹 소셜 로그인 성공 처리 (Spring Security 리다이렉트 경로).
    // 기존/신규 판별은 CustomOAuthService 가 이미 했으므로 DB 를 다시 조회하지 않고 공통 처리만 태운다
    @Transactional
    public OauthLoginResponse handleLoginSuccess(OAuthMember member) {
        OAuthResponse info = member.getOauthInfo();
        validateSupportedProvider(info.getProvider());
        if (member.isNewUser()) {
            return issueSignupResult(new VerifiedSocialIdentity(
                    info.getProvider(),
                    info.getProviderUid(),
                    info.getEmail(),
                    info.getName()
            ));
        }
        return loginExistingUser(member.getUser());
    }

    // 모바일 SDK 로그인 공통 입구.
    // 검증기(카카오/Apple)가 제공자 토큰을 서버에서 검증해 만든 신원만 받는다. FE 입력으로 만든 값은 절대 넘기지 않는다
    @Transactional
    public OauthLoginResponse loginWithVerifiedIdentity(VerifiedSocialIdentity identity) {
        validateSupportedProvider(identity.provider());
        return oauthAccountRepository
                .findByProviderAndProviderUid(identity.provider(), identity.providerUid())
                .map(account -> loginExistingUser(account.getUser()))
                .orElseGet(() -> issueSignupResult(identity));
    }

    private void validateSupportedProvider(SocialProvider provider) {
        if (provider != SocialProvider.KAKAO && provider != SocialProvider.APPLE) {
            throw new OauthException(OauthErrorCode.NOT_SUPPORT_PROVIDER);
        }
    }

    // 기존 회원: 계정 상태 확인 후 access/refresh 토큰 발급 (웹·모바일 공통)
    private OauthLoginResponse loginExistingUser(User user) {
        validateUserStatus(user);
        return OauthLoginResponse.ofExisting(login(user));
    }

    // 신규 회원: 임시 signup 토큰 발급 (웹·모바일 공통).
    // 명세 v0.3: 신규 가입은 제공자 이메일이 필수. 기존 회원은 providerUid 로 식별하므로 이 검사를 여기서만 한다
    private OauthLoginResponse issueSignupResult(VerifiedSocialIdentity identity) {
        if (identity.email() == null || identity.email().isBlank()) {
            throw new OauthException(OauthErrorCode.EMAIL_NOT_PROVIDED);
        }

        String signupToken = jwtUtil.createSignupToken(
                identity.provider().name(),
                identity.providerUid(),
                identity.name(),
                identity.email()
        );
        // email 은 프론트가 온보딩 화면 아이디 칸을 채우는 용도로 함께 반환
        return OauthLoginResponse.ofNew(signupToken, identity.email());
    }

    // 정지·휴면·탈퇴 계정은 소셜 로그인 토큰을 발급하지 않는다 (AuthService.reissue 와 같은 기준).
    // 발급 후에는 JwtAuthFilter 의 매 요청 상태 검사가 막아주지만, 로그인 단계에서 바로 거절해야 FE 가 안내할 수 있다
    private void validateUserStatus(User user) {
        UserStatus status = user.getStatus();
        if (status == UserStatus.SUSPENDED) {
            throw new AuthException(AuthErrorCode.SUSPENDED_ACCOUNT);
        }
        if (status == UserStatus.INACTIVE) {
            throw new AuthException(AuthErrorCode.INACTIVE_ACCOUNT);
        }
        if (status == UserStatus.DELETED) {
            throw new AuthException(AuthErrorCode.DELETED_ACCOUNT);
        }
    }

    // 로그인 결과를 일회성 코드에 담아 Redis에 저장(짧은 TTL). 성공 핸들러가 프론트로 code만 리다이렉트
    public String issueExchangeCode(OauthLoginResponse result) {
        String code = UUID.randomUUID().toString();
        try {
            String json = objectMapper.writeValueAsString(result);
            stringRedisTemplate.opsForValue().set(
                    EXCHANGE_KEY_PREFIX + code,
                    json,
                    Duration.ofSeconds(EXCHANGE_CODE_TTL_SECONDS)
            );
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("소셜 로그인 결과 직렬화에 실패했습니다.", e);
        }
        return code;
    }

    // 프론트가 code로 실제 로그인 결과를 교환(1회용: 조회와 동시에 삭제)
    public OauthLoginResponse exchangeCode(String code) {
        String json = stringRedisTemplate.opsForValue().getAndDelete(EXCHANGE_KEY_PREFIX + code);
        if (json == null) {
            throw new OauthException(OauthErrorCode.INVALID_EXCHANGE_CODE);
        }
        try {
            return objectMapper.readValue(json, OauthLoginResponse.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("소셜 로그인 결과 역직렬화에 실패했습니다.", e);
        }
    }

    // 소셜 회원가입: 임시 토큰 + 온보딩 정보로 User + OauthAccount 생성 후 토큰 발급
    @Transactional
    public TokenResponse signup(OauthSignupRequest request) {
        String signupToken = request.signupToken();
        if (!jwtUtil.isValid(signupToken) || !"signup".equals(jwtUtil.getType(signupToken))) {
            throw new OauthException(OauthErrorCode.INVALID_SIGNUP_TOKEN);
        }

        SocialProvider provider;
        try {
            provider = SocialProvider.valueOf(jwtUtil.getProvider(signupToken));
        } catch (IllegalArgumentException e) {
            throw new OauthException(OauthErrorCode.NOT_SUPPORT_PROVIDER);
        }
        validateSupportedProvider(provider);
        String providerUid = jwtUtil.getProviderUid(signupToken);
        // 이메일(아이디)은 사용자가 수정할 수 없으므로 요청 본문이 아닌 서명된 토큰에서 읽음
        String email = jwtUtil.getEmail(signupToken);

        if (provider == SocialProvider.APPLE) {
            appleCredentials.getObject().validateSignup(signupToken);
        }

        if (oauthAccountRepository.findByProviderAndProviderUid(provider, providerUid).isPresent()) {
            throw new OauthException(OauthErrorCode.ALREADY_REGISTERED);
        }

        Gender gender = convertGender(request.genderCode());
        LocalDate birthDate = convertBirthDate(request.birthDatePrefix(), request.genderCode());

        // 약관의 "만 14세 이상" 체크와 별개로 생년월일로도 확인한다
        if (isUnderMinimumAge(birthDate, LocalDate.now(SERVICE_ZONE))) {
            throw new OauthException(OauthErrorCode.UNDER_MINIMUM_AGE);
        }

        // 약관은 회원을 저장하기 전에 검증한다. 실패하면 User·소셜 계정·약관 동의가 하나도 저장되지 않는다.
        Map<Long, Terms> termsById = validateTerms(request.terms());

        User user = User.builder()
                .name(request.name())
                .gender(gender)
                .birthDate(birthDate)
                .build();
        User savedUser = userRepository.saveAndFlush(user);

        // 위 사전 검사와 insert 사이에 같은 소셜 계정으로 가입이 먼저 끝나는 동시 요청은 DB unique 로만 막힌다.
        // unique 위반을 DataIntegrityViolationException 으로 받아 409 로 바꾼다.
        // 예외가 나면 트랜잭션은 롤백되고 사용자 데이터는 남지 않는다.
        OauthAccount oauthAccount = OauthAccount.builder()
                .user(savedUser)
                .provider(provider)
                .providerUid(providerUid)
                .email(email)
                .build();
        try {
            oauthAccountRepository.saveAndFlush(oauthAccount);
        } catch (DataIntegrityViolationException e) {
            throw new OauthException(OauthErrorCode.ALREADY_REGISTERED);   // (provider, provider_uid) unique, V56
        }

        saveTerms(savedUser, request.terms(), termsById);

        if (provider == SocialProvider.APPLE) {
            appleCredentials.getObject().attachSignup(signupToken, savedUser);
        }

        // 가입 완료 이벤트. 이 트랜잭션이 커밋된 뒤에만 기록되므로, 아래 토큰 발급이 실패해 롤백되면 남지 않는다
        SuccessEventLog.signupCompleted(savedUser.getId(), provider.name());

        return login(savedUser);
    }

    // 약관 요청 검증. 통과하면 저장에 다시 쓰도록 termId → Terms 를 돌려준다.
    // - 같은 약관 ID 를 두 번 보냈거나 존재하지 않는 약관 ID → OAUTH400_8 (클라이언트 요청 오류)
    // - 필수(MANDATORY) 약관이 빠졌거나 동의하지 않음 → OAUTH400_7
    private Map<Long, Terms> validateTerms(List<TermAgreementRequest> requestedTerms) {
        Map<Long, Terms> termsById = termsRepository.findAll().stream()
                .collect(Collectors.toMap(Terms::getTermId, Function.identity()));

        Set<Long> requestedIds = new HashSet<>();
        Set<Long> agreedIds = new HashSet<>();
        for (TermAgreementRequest term : requestedTerms) {
            boolean duplicated = !requestedIds.add(term.termId());
            if (duplicated || !termsById.containsKey(term.termId())) {
                throw new OauthException(OauthErrorCode.INVALID_TERMS);
            }
            if (term.agreed()) {
                agreedIds.add(term.termId());
            }
        }

        boolean allMandatoryAgreed = termsById.values().stream()
                .filter(terms -> terms.getType() == TermsType.MANDATORY)
                .allMatch(terms -> agreedIds.contains(terms.getTermId()));
        if (!allMandatoryAgreed) {
            throw new OauthException(OauthErrorCode.REQUIRED_TERMS_NOT_AGREED);
        }

        return termsById;
    }

    // 약관 동의 저장 (termId 기반). 검증을 통과한 약관만 들어온다.
    private void saveTerms(User user, List<TermAgreementRequest> terms, Map<Long, Terms> termsById) {
        List<UserTerms> entities = terms.stream()
                .map(term -> UserTerms.builder()
                        .user(user)
                        .terms(termsById.get(term.termId()))
                        .isAgreed(term.agreed())
                        .agreedAt(LocalDateTime.now())
                        .build())
                .toList();
        userTermsRepository.saveAll(entities);
    }

    // access/refresh 토큰 발급 + RefreshToken 저장
    private TokenResponse login(User user) {
        AuthMember authMember = new AuthMember(user);
        String accessToken = jwtUtil.createAccessToken(authMember);
        String refreshToken = jwtUtil.createRefreshToken(authMember);

        saveRefreshToken(user, refreshToken);

        LoginUserResponse loginUserResponse = new LoginUserResponse(
                user.getId(),
                user.getName(),
                user.getCurrentMode(),
                user.getOnboardingCompleted()
        );

        return new TokenResponse(
                "Bearer",
                accessToken,
                refreshToken,
                jwtUtil.getAccessTokenExpiration(),
                loginUserResponse
        );
    }

    private void saveRefreshToken(User user, String refreshToken) {
        String refreshTokenHash = hashToken(refreshToken);
        stringRedisTemplate.opsForValue().set(
                "refreshToken:" + refreshTokenHash,
                String.valueOf(user.getId()),
                Duration.ofMillis(jwtUtil.getRefreshTokenExpiration())
        );
    }

    // TODO: AuthService의 동일 로직과 중복 → 추후 공용 유틸로 추출 제안
    private Gender convertGender(String genderCode) {
        return switch (genderCode) {
            case "1", "3" -> Gender.MALE;
            case "2", "4" -> Gender.FEMALE;
            default -> throw new OauthException(OauthErrorCode.INVALID_SIGNUP_INFO);
        };
    }

    private LocalDate convertBirthDate(String birthDatePrefix, String genderCode) {
        int yearPrefix = switch (genderCode) {
            case "1", "2" -> 1900;
            case "3", "4" -> 2000;
            default -> throw new OauthException(OauthErrorCode.INVALID_SIGNUP_INFO);
        };

        int year = yearPrefix + Integer.parseInt(birthDatePrefix.substring(0, 2));
        int month = Integer.parseInt(birthDatePrefix.substring(2, 4));
        int day = Integer.parseInt(birthDatePrefix.substring(4, 6));

        try {
            return LocalDate.of(year, month, day);
        } catch (DateTimeException e) {
            throw new OauthException(OauthErrorCode.INVALID_SIGNUP_INFO);
        }
    }

    // 만 나이가 최소 가입 나이보다 적으면 true. 14번째 생일 당일부터 가입할 수 있다.
    // 아직 오지 않은 날짜(미래 생년월일)도 만 나이가 음수라 여기서 함께 걸러진다.
    static boolean isUnderMinimumAge(LocalDate birthDate, LocalDate today) {
        return Period.between(birthDate, today).getYears() < MINIMUM_SIGNUP_AGE;
    }

    private String hashToken(String token) {
        try {
            MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");
            byte[] hashedToken = messageDigest.digest(token.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hashedToken);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("토큰 해시에 실패했습니다.", e);
        }
    }
}
