package com.umc.bscene.domain.search.document;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 밴드 장르·지역이 복수가 되어도 ES 필드명은 genre/region을 유지해야 한다.
 * SearchService의 장르·지역 필터가 세 인덱스 공통으로 genre/region term을 쓰기 때문이다.
 */
class SearchDocumentGenreFieldTest {

    private MappingElasticsearchConverter converter;

    @BeforeEach
    void setUp() {
        converter = new MappingElasticsearchConverter(new SimpleElasticsearchMappingContext());
        converter.afterPropertiesSet();
    }

    @Test
    void 밴드_문서는_장르와_지역을_genre_region_필드에_배열로_색인한다() {
        BandDocument band = BandDocument.builder()
                .id(1L)
                .genres(List.of("METAL", "HARD_ROCK"))
                .regions(List.of("SEOUL"))
                .build();

        Document document = Document.create();
        converter.write(band, document);

        assertThat(document.get("genre")).isEqualTo(List.of("METAL", "HARD_ROCK"));
        assertThat(document.get("region")).isEqualTo(List.of("SEOUL"));
        assertThat(document.containsKey("genres")).isFalse();
    }

    @Test
    void 게시물_문서도_밴드_장르와_지역을_genre_region_필드에_색인한다() {
        PostDocument post = PostDocument.builder()
                .id(1L)
                .genres(List.of("INDIE"))
                .regions(List.of("BUSAN", "SEOUL"))
                .build();

        Document document = Document.create();
        converter.write(post, document);

        assertThat(document.get("genre")).isEqualTo(List.of("INDIE"));
        assertThat(document.get("region")).isEqualTo(List.of("BUSAN", "SEOUL"));
    }

    @Test
    void 단일_값으로_색인된_기존_문서도_목록으로_읽는다() {
        Document document = Document.create();
        document.put("id", 1L);
        document.put("genre", "INDIE");
        document.put("region", "SEOUL");

        BandDocument band = converter.read(BandDocument.class, document);

        assertThat(band.getGenres()).containsExactly("INDIE");
        assertThat(band.getRegions()).containsExactly("SEOUL");
    }
}
