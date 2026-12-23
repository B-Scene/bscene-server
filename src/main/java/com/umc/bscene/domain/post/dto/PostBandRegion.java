package com.umc.bscene.domain.post.dto;

import com.umc.bscene.domain.auth.enums.onboarding.Region;

/** 게시물별 밴드 지역 프로젝션 (청크 id IN 조회) */
public record PostBandRegion(
        Long postId,
        Region region
) {
}
