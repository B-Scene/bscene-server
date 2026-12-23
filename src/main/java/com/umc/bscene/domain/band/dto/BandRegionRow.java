package com.umc.bscene.domain.band.dto;

import com.umc.bscene.domain.auth.enums.onboarding.Region;

/** 밴드별 지역 프로젝션 (청크 id IN 조회) */
public record BandRegionRow(
        Long bandId,
        Region region
) {
}
