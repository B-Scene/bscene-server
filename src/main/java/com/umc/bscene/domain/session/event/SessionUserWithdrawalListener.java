package com.umc.bscene.domain.session.event;

import com.umc.bscene.domain.session.enums.ApplicationStatus;
import com.umc.bscene.domain.session.repository.SessionApplicationRepository;
import com.umc.bscene.domain.session.repository.SessionApplicationSubmissionRepository;
import com.umc.bscene.domain.session.repository.SessionBasicProfileRepository;
import com.umc.bscene.domain.session.repository.SessionRecruitmentInterestRepository;
import com.umc.bscene.domain.session.repository.SessionRecruitmentSearchKeywordRepository;
import com.umc.bscene.domain.session.repository.SessionRecruitmentViewRepository;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 회원 탈퇴 시 세션 도메인 정리.
 * - 세션 기본 프로필(이메일·생년월일·사진) 삭제
 * - 진행 중인 지원(PENDING, BAND_ACCEPTED)은 취소, 지원서는 비공개 soft delete + 실명 스냅샷 익명화
 *   (제출 이력과 대화방이 지원서를 FK로 참조하므로 행은 남긴다)
 * - 관심 공고·최근 본 공고·검색어 삭제
 */
@Component
@RequiredArgsConstructor
public class SessionUserWithdrawalListener {

    private static final List<ApplicationStatus> IN_PROGRESS =
            List.of(ApplicationStatus.PENDING, ApplicationStatus.BAND_ACCEPTED);

    private final SessionBasicProfileRepository sessionBasicProfileRepository;
    private final SessionApplicationRepository sessionApplicationRepository;
    private final SessionApplicationSubmissionRepository submissionRepository;
    private final SessionRecruitmentInterestRepository interestRepository;
    private final SessionRecruitmentViewRepository viewRepository;
    private final SessionRecruitmentSearchKeywordRepository searchKeywordRepository;

    @EventListener
    public void handle(UserWithdrawnEvent event) {
        Long userId = event.userId();

        sessionBasicProfileRepository.deleteAllByUserId(userId);
        submissionRepository.cancelAllByApplicantUserId(userId, IN_PROGRESS);
        sessionApplicationRepository.withdrawAllByUserId(userId, User.WITHDRAWN_NAME, LocalDateTime.now());
        interestRepository.deleteAllByUserId(userId);
        viewRepository.deleteAllByUserId(userId);
        searchKeywordRepository.deleteAllByUserId(userId);
    }
}
