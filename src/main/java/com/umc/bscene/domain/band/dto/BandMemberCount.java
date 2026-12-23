package com.umc.bscene.domain.band.dto;

/** 밴드별 멤버 수 집계 프로젝션 (상태별 COUNT, 밴드 id로 GROUP BY) */
public record BandMemberCount(
        Long bandId,
        Long memberCount
) {
}
