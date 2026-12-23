package com.umc.bscene.domain.search.dto.index;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 밴드 문서 색인 원천 (BandPort 청크 조회 결과).
 * 스칼라는 DTO projection, 컬렉션(장르·지역)은 청크 id IN 조회로 band 어댑터가 채운다.
 */
public record BandIndexSource(
        Long id,
        String name,
        String description,
        List<Genre> genres,
        List<Region> regions,
        LocalDateTime createdAt,
        String profileImageUrl
) {
}
