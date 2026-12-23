package com.umc.bscene.domain.band.dto;

import java.time.LocalDateTime;

/** 검색 재색인 청크 조회용 밴드 스칼라 프로젝션 (장르·지역은 별도 IN 조회) */
public record BandIndexRow(
        Long id,
        String name,
        String description,
        LocalDateTime createdAt,
        String profileImageUrl
) {
}
