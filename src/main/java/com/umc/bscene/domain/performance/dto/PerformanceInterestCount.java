package com.umc.bscene.domain.performance.dto;

/** 공연별 관심 등록 수 집계 프로젝션 (공연 id로 GROUP BY) */
public record PerformanceInterestCount(
        Long performanceId,
        Long interestCount
) {
}
