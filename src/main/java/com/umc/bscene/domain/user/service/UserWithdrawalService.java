package com.umc.bscene.domain.user.service;

import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import com.umc.bscene.domain.user.exception.UserException;
import com.umc.bscene.domain.user.repository.FanProfileRepository;
import com.umc.bscene.domain.user.repository.UserAvailableModesRepository;
import com.umc.bscene.domain.user.repository.UserBlockRepository;
import com.umc.bscene.domain.user.repository.UserGenresRepository;
import com.umc.bscene.domain.user.repository.UserRegionsRepository;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.domain.user.response.code.UserErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원 탈퇴.
 *
 * 처리 정책
 * - 계정 : User 행은 남기고 DELETED로 전환, 실명은 "탈퇴한 사용자"로 익명화한다.
 *          (댓글 외의 대화·신고·참여 이력이 FK로 참조하므로 행 삭제 대신 익명화)
 *          로그인 수단(로컬 자격증명·소셜 연결)은 삭제해 같은 소셜 계정으로 새로 가입할 수 있게 하고,
 *          Apple 계정은 연결 해제(revoke)를 예약한다. 발급된 토큰은 매 요청·재발급의 상태 검사로 막힌다.
 * - 프로필 : 팬 프로필·밴드 멤버 프로필·세션 기본 프로필을 삭제(닉네임 반환)하고, 지원서는 비공개 soft delete한다.
 * - 콘텐츠 : 작성한 댓글과 좋아요는 삭제, 팔로우·관심·알림·검색 기록 등 개인 활동 데이터도 삭제한다.
 *            게시물·공연·라이브·다시보기는 밴드 소유라 그대로 남고, 1:1 대화 기록은 상대방을 위해 남긴다.
 * - 밴드 오너 : 가장 먼저 합류한 정식 멤버에게 오너를 넘긴다. 넘길 사람이 없으면
 *              검수 중 밴드는 삭제하고, 공개 밴드는 활동 기록을 남긴 채 초대·모집만 정리한다.
 * - 진행 중인 라이브에 송출자·공동 진행자로 참여 중이면 탈퇴할 수 없다.
 *
 * 도메인별 정리는 UserWithdrawnEvent 리스너가 같은 트랜잭션에서 수행한다 (이벤트 주석 참고).
 */
@Service
@RequiredArgsConstructor
public class UserWithdrawalService {

    private final UserRepository userRepository;
    private final FanProfileRepository fanProfileRepository;
    private final UserGenresRepository userGenresRepository;
    private final UserRegionsRepository userRegionsRepository;
    private final UserAvailableModesRepository userAvailableModesRepository;
    private final UserBlockRepository userBlockRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public void withdraw(Long userId) {
        // 같은 계정의 동시 탈퇴 요청을 직렬화하고, 먼저 끝난 요청 뒤에는 중복 처리하지 않는다
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new UserException(UserErrorCode.USER_NOT_FOUND));
        if (user.isWithdrawn()) {
            throw new UserException(UserErrorCode.ALREADY_WITHDRAWN);
        }

        eventPublisher.publishEvent(new UserWithdrawnEvent(userId));

        fanProfileRepository.deleteAllByUserId(userId);
        userGenresRepository.deleteAllByUser(user);
        userRegionsRepository.deleteAllByUser(user);
        userAvailableModesRepository.deleteAllByUserId(userId);
        userBlockRepository.deleteAllInvolvingUser(userId);

        // 리스너가 영속성 컨텍스트를 비웠더라도 변경이 반영되도록 다시 조회해 상태를 바꾼다
        userRepository.findById(userId)
                .orElseThrow(() -> new UserException(UserErrorCode.USER_NOT_FOUND))
                .withdraw();
    }
}
