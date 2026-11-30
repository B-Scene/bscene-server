package com.umc.bscene.domain.performance.event;

import com.umc.bscene.domain.performance.enums.ParticipationStatus;
import com.umc.bscene.domain.performance.repository.PerformanceInterestRepository;
import com.umc.bscene.domain.performance.repository.PerformanceParticipationRepository;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 회원 탈퇴 시 공연 도메인 정리.
 * 관심 공연과 참여 예정(공연 알림 대상)은 삭제하고, 참여 완료 기록은 공연 참여 집계를 위해 익명 사용자로 남긴다.
 */
@Component
@RequiredArgsConstructor
public class PerformanceUserWithdrawalListener {

    private final PerformanceInterestRepository performanceInterestRepository;
    private final PerformanceParticipationRepository performanceParticipationRepository;

    @EventListener
    public void handle(UserWithdrawnEvent event) {
        performanceInterestRepository.deleteAllByUserId(event.userId());
        performanceParticipationRepository.deleteAllByUserIdAndStatus(event.userId(), ParticipationStatus.SCHEDULED);
    }
}
