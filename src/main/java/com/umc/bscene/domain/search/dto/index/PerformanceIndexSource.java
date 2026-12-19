package com.umc.bscene.domain.search.dto.index;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 공연 문서 색인 원천 (PerformancePort 청크 조회 결과).
 * 밴드는 비정규화에 쓰는 id·이름만 조인해서 담는다 — PerformanceRepository가 JPQL constructor expression으로 바로 만든다.
 */
public record PerformanceIndexSource(
        Long id,
        String title,
        String description,
        Genre genre,
        Region region,
        LocalDate performanceDate,
        LocalTime startTime,
        String venue,
        String posterImageUrl,
        Long bandId,
        String bandName
) {
}
