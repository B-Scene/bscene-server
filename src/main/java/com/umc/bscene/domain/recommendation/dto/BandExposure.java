package com.umc.bscene.domain.recommendation.dto;

import java.time.LocalDateTime;

/** 노출 피로도 감쇠 계산용 밴드별 추천 노출 시각 프로젝션 (노출 로그 1건 = 1행) */
public record BandExposure(
        Long bandId,
        LocalDateTime exposedAt
) {
}
