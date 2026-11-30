package com.umc.bscene.domain.recommendation.event;

import com.umc.bscene.domain.recommendation.repository.BandInteractionRepository;
import com.umc.bscene.domain.recommendation.repository.BandRecommendationLogRepository;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

// 회원 탈퇴 시 추천용 행동 데이터(밴드 상호작용·추천 노출 로그) 삭제
@Component
@RequiredArgsConstructor
public class RecommendationUserWithdrawalListener {

    private final BandInteractionRepository bandInteractionRepository;
    private final BandRecommendationLogRepository bandRecommendationLogRepository;

    @EventListener
    public void handle(UserWithdrawnEvent event) {
        bandInteractionRepository.deleteAllByUserId(event.userId());
        bandRecommendationLogRepository.deleteAllByUserId(event.userId());
    }
}
