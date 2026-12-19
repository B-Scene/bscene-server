package com.umc.bscene.domain.search.dto.index;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;

import java.time.LocalDateTime;

/**
 * 밴드 문서 색인 원천 (BandPort 청크 조회 결과).
 * 전체 재색인이 엔티티 대신 색인에 필요한 스칼라만 DTO projection으로 읽기 위한 타입 —
 * BandRepository가 JPQL constructor expression으로 바로 만든다.
 */
public record BandIndexSource(
        Long id,
        String name,
        String description,
        Genre genre,
        Region region,
        LocalDateTime createdAt,
        String profileImageUrl
) {
}
