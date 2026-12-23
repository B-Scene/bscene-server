package com.umc.bscene.domain.band.adapter;

import com.umc.bscene.domain.band.service.BandRecommendationService;
import com.umc.bscene.domain.fanhome.dto.response.FanHomeResponse.RecommendedBandItem;
import com.umc.bscene.domain.fanhome.port.BandPort;
import com.umc.bscene.domain.recommendation.enums.RecommendationSurface;
import lombok.RequiredArgsConstructor;

import java.util.List;
import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;

/**
 * 팬홈의 BandPort를 band 도메인이 구현하는 어댑터.
 * 기존 밴드 추천 로직(BandRecommendationService)을 재사용하고, 팬홈이 필요로 하는 필드만 추려 반환한다.
 */
@RequiredArgsConstructor
public class FanHomeAdapter implements BandPort {

    private final BandRecommendationService bandRecommendationService;

    @Override
    public List<RecommendedBandItem> recommendTopBands(Long userId, int limit) {
        // 첫 페이지에서 limit개만 조회 (cursor = null → 상위 점수부터), 노출 로그에는 팬홈 노출로 남긴다
        return bandRecommendationService.getRecommendedBands(userId, null, limit, true, RecommendationSurface.FAN_HOME)
                .bands().stream()
                .map(band -> new RecommendedBandItem(
                        band.bandId(),
                        band.name(),
                        band.genres().stream().map(Genre::getName).toList(),
                        band.regions().stream().map(Region::getName).toList(),
                        band.profileImageUrl()
                ))
                .toList();
    }
}
