package com.umc.bscene.domain.recommendation.service;

import com.umc.bscene.domain.recommendation.repository.BandInteractionRepository;
import com.umc.bscene.domain.recommendation.repository.BandRecommendationLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InteractionService {

    private static final long CLICK_DEDUP_WINDOW_MINUTES = 10;

    private final BandInteractionRepository bandInteractionRepository;
    private final BandRecommendationLogRepository bandRecommendationLogRepository;

    // 사용자-밴드 클릭 상호작용 기록 (SELECT 없이 upsert 네이티브 쿼리로 원자 처리, 중복 제거 기간 내 재조회는 무시)
    @Transactional
    public void recordClick(Long userId, Long bandId) {
        recordClick(userId, bandId, null);
    }

    // recommendationRequestId가 있으면 추천 경유 클릭으로 보고 해당 노출 로그에 첫 클릭 시각을 찍는다.
    // 누적 클릭(BandInteraction)은 경유 여부와 무관하게 항상 기록한다 (추천 점수의 관심 시드로 쓰이므로)
    @Transactional
    public void recordClick(Long userId, Long bandId, String recommendationRequestId) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime dedupBefore = now.minusMinutes(CLICK_DEDUP_WINDOW_MINUTES);
        bandInteractionRepository.upsertInteraction(userId, bandId, now, dedupBefore, now);

        if (recommendationRequestId != null && !recommendationRequestId.isBlank()) {
            bandRecommendationLogRepository.markClicked(recommendationRequestId.strip(), userId, bandId, now);
        }
    }
}
