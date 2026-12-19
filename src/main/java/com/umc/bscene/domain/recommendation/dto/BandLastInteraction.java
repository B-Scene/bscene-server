package com.umc.bscene.domain.recommendation.dto;

import java.time.LocalDateTime;

/** 노출 피로도 리셋 시점 판단용 밴드별 마지막 클릭(관심) 시각 프로젝션 */
public record BandLastInteraction(
        Long bandId,
        LocalDateTime lastInteractedAt
) {
}
