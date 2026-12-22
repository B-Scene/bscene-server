package com.umc.bscene.domain.search.service;

import co.elastic.clients.elasticsearch._types.FieldValue;
import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// 검색 필터(장르·지역 복수 선택)로 고른 값이 ES terms 필터 값으로 바뀌는 규칙 단위테스트.
class SearchFilterValuesTest {

    @Test
    void 고른_값을_순서대로_ES_필터_값으로_바꾼다() {
        List<FieldValue> values = SearchService.toFilterValues(List.of(Genre.INDIE, Genre.HARD_ROCK));

        assertThat(values).extracting(FieldValue::stringValue).containsExactly("INDIE", "HARD_ROCK");
    }

    @Test
    void 하나만_골라도_같은_방식으로_동작한다() {
        List<FieldValue> values = SearchService.toFilterValues(List.of(Region.SEOUL));

        assertThat(values).extracting(FieldValue::stringValue).containsExactly("SEOUL");
    }

    @Test
    void 같은_값을_여러_번_보내면_한_번만_쓴다() {
        List<FieldValue> values =
                SearchService.toFilterValues(List.of(Genre.INDIE, Genre.HARD_ROCK, Genre.INDIE));

        assertThat(values).extracting(FieldValue::stringValue).containsExactly("INDIE", "HARD_ROCK");
    }

    @Test
    void 선택하지_않았으면_빈_목록이라_필터를_걸지_않는다() {
        assertThat(SearchService.toFilterValues(null)).isEmpty();
        assertThat(SearchService.toFilterValues(List.of())).isEmpty();
    }

    @Test
    void 목록에_빈_값이_섞여_있으면_무시한다() {
        List<FieldValue> values = SearchService.toFilterValues(Arrays.asList(Region.SEOUL, null));

        assertThat(values).extracting(FieldValue::stringValue).containsExactly("SEOUL");
    }
}
