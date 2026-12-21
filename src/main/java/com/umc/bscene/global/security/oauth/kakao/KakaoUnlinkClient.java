package com.umc.bscene.global.security.oauth.kakao;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * 회원 탈퇴 시 카카오 앱 연결을 끊는다 (POST /v1/user/unlink, Admin 키 방식).
 * <p>
 * 사용자 토큰을 보관하지 않으므로 카카오 콘솔의 Admin 키와 회원번호(providerUid)로 호출한다.
 * 탈퇴는 이미 끝난 뒤 호출되므로 실패해도 예외를 던지지 않고 결과만 돌려준다.
 * Admin 키는 모든 사용자 정보에 접근할 수 있는 키라 로그·예외 메시지에 절대 남기지 않는다.
 */
@Slf4j
public final class KakaoUnlinkClient {

    static final String UNLINK_URI = "https://kapi.kakao.com/v1/user/unlink";
    // 앱과 연결되지 않은 사용자 — 이미 연결이 끊긴 상태이므로 성공으로 본다
    static final int NOT_REGISTERED_USER = -101;

    private final RestClient restClient;
    private final String adminKey;

    public KakaoUnlinkClient(RestClient restClient, String adminKey) {
        this.restClient = restClient;
        this.adminKey = adminKey == null || adminKey.isBlank() ? null : adminKey.trim();
    }

    public UnlinkResult unlink(String providerUid) {
        if (adminKey == null) {
            log.warn("카카오 Admin 키(KAKAO_ADMIN_KEY)가 없어 카카오 연결 해제를 건너뜁니다.");
            return UnlinkResult.SKIPPED;
        }
        if (!isKakaoUserId(providerUid)) {
            log.warn("카카오 회원번호 형식이 아니어서 연결 해제를 건너뜁니다.");
            return UnlinkResult.SKIPPED;
        }

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("target_id_type", "user_id");
        form.add("target_id", providerUid);

        try {
            restClient.post()
                    .uri(UNLINK_URI)
                    .header(HttpHeaders.AUTHORIZATION, "KakaoAK " + adminKey)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .toBodilessEntity();
            return UnlinkResult.UNLINKED;
        } catch (RestClientResponseException exception) {
            // 예외 메시지에 응답 본문이 통째로 들어가므로 상태·코드만 남긴다
            Integer kakaoCode = readKakaoErrorCode(exception);
            if (Integer.valueOf(NOT_REGISTERED_USER).equals(kakaoCode)) {
                return UnlinkResult.ALREADY_UNLINKED;
            }
            log.warn("카카오 연결 해제 실패. status={}, code={}", exception.getStatusCode().value(), kakaoCode);
            return UnlinkResult.FAILED;
        } catch (RestClientException exception) {
            // 타임아웃, 연결 실패
            log.warn("카카오 연결 해제 호출 실패. cause={}", exception.getClass().getSimpleName());
            return UnlinkResult.FAILED;
        }
    }

    // 카카오 회원번호는 양의 정수. 다른 값이 폼에 섞여 다른 사용자를 가리키지 않도록 숫자만 허용한다
    private static boolean isKakaoUserId(String providerUid) {
        return providerUid != null && !providerUid.isBlank()
                && providerUid.chars().allMatch(character -> character >= '0' && character <= '9');
    }

    private static Integer readKakaoErrorCode(RestClientResponseException exception) {
        try {
            KakaoError error = exception.getResponseBodyAs(KakaoError.class);
            return error == null ? null : error.code();
        } catch (RestClientException | HttpMessageConversionException parseFailure) {
            return null;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record KakaoError(Integer code) {
    }

    public enum UnlinkResult {
        UNLINKED,
        ALREADY_UNLINKED,
        SKIPPED,
        FAILED
    }
}
