package com.umc.bscene.domain.post.dto;

import java.time.LocalDateTime;

/** 밴드별 가장 최근 포스트 작성 시각 프로젝션 (포스트 createdAt 중 최댓값) */
public record BandLatestActivity(
        Long bandId,
        LocalDateTime latestActivityAt
) {
}
