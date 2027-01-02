package com.umc.bscene.domain.band.dto;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;

import java.util.Collection;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 추천 밴드 목록 필터. 같은 항목 안의 복수 선택은 OR, 장르와 지역 사이는 AND로 묶는다.
 * 비어 있는 항목은 조건 없음(전체)으로 본다.
 */
public record BandRecommendFilter(Set<Genre> genres, Set<Region> regions) {

    private static final BandRecommendFilter NONE = new BandRecommendFilter(Set.of(), Set.of());

    public static BandRecommendFilter none() {
        return NONE;
    }

    // 쿼리 파라미터 생략(null)과 "INDIE,"처럼 빈 값이 섞여 들어온 null 원소를 걸러낸다
    public static BandRecommendFilter of(Collection<Genre> genres, Collection<Region> regions) {
        return new BandRecommendFilter(toSet(genres), toSet(regions));
    }

    public boolean isActive() {
        return !genres.isEmpty() || !regions.isEmpty();
    }

    public boolean matches(Band band) {
        return (genres.isEmpty() || band.hasAnyGenre(genres))
                && (regions.isEmpty() || band.hasAnyRegion(regions));
    }

    private static <T> Set<T> toSet(Collection<T> values) {
        return values == null
                ? Set.of()
                : values.stream().filter(Objects::nonNull).collect(Collectors.toUnmodifiableSet());
    }
}
