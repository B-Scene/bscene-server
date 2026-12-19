package com.umc.bscene.domain.follow.dto;

/** 밴드별 팔로워 수 집계 프로젝션 (밴드 id로 GROUP BY) */
public record BandFollowerCount(
        Long bandId,
        Long followerCount
) {
}
