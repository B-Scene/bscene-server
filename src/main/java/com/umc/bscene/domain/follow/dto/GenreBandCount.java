package com.umc.bscene.domain.follow.dto;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;

/** 사용자가 팔로우한 밴드의 장르별 밴드 수 집계 프로젝션 (장르로 GROUP BY) */
public record GenreBandCount(
        Genre genre,
        Long bandCount
) {
}
