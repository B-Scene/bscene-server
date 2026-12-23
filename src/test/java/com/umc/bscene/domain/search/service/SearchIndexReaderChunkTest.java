package com.umc.bscene.domain.search.service;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.post.enums.PostType;
import com.umc.bscene.domain.search.document.BandDocument;
import com.umc.bscene.domain.search.document.PerformanceDocument;
import com.umc.bscene.domain.search.document.PostDocument;
import com.umc.bscene.domain.search.dto.index.BandIndexSource;
import com.umc.bscene.domain.search.dto.index.PerformanceIndexSource;
import com.umc.bscene.domain.search.dto.index.PostIndexSource;
import com.umc.bscene.domain.search.port.BandPort;
import com.umc.bscene.domain.search.port.FollowPort;
import com.umc.bscene.domain.search.port.PerformancePort;
import com.umc.bscene.domain.search.port.PostPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 전체 재색인 청크 읽기의 문서 변환·popularity 매핑 검증 (#303).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("검색 재색인 청크 읽기")
class SearchIndexReaderChunkTest {

    @Mock
    private BandPort bandPort;
    @Mock
    private PerformancePort performancePort;
    @Mock
    private PostPort postPort;
    @Mock
    private FollowPort followPort;

    private SearchIndexReader reader;

    @BeforeEach
    void setUp() {
        reader = new SearchIndexReader(bandPort, performancePort, postPort, followPort);
    }

    @Test
    @DisplayName("밴드 청크는 팔로워 수 Map에서 popularity를 채우고, 팔로워가 없으면 0이다")
    void bandChunkUsesFollowerCounts() {
        when(bandPort.findChunkForIndexing(0L, 2)).thenReturn(List.of(bandSource(1L), bandSource(2L)));

        List<BandDocument> documents = reader.loadBandChunk(0L, 2, Map.of(1L, 5L));

        assertThat(documents).extracting(BandDocument::getId, BandDocument::getPopularity)
                .containsExactly(tuple(1L, 5L), tuple(2L, 0L));
        assertThat(documents.getFirst().getGenres()).containsExactly(Genre.INDIE.name());
    }

    @Test
    @DisplayName("공연 청크는 관심 등록 수를 청크의 공연 id로만 집계한다")
    void performanceChunkCountsInterestsByChunkIds() {
        when(performancePort.findActiveChunkForIndexing(10L, 2))
                .thenReturn(List.of(performanceSource(11L), performanceSource(12L)));
        when(performancePort.countInterestsByPerformanceIds(List.of(11L, 12L))).thenReturn(Map.of(12L, 3L));

        List<PerformanceDocument> documents = reader.loadPerformanceChunk(10L, 2);

        verify(performancePort).countInterestsByPerformanceIds(List.of(11L, 12L));
        assertThat(documents).extracting(PerformanceDocument::getId, PerformanceDocument::getPopularity)
                .containsExactly(tuple(11L, 0L), tuple(12L, 3L));
        assertThat(documents.getFirst().getBandName()).isEqualTo("밴드");
    }

    @Test
    @DisplayName("게시물 청크는 올린 밴드의 팔로워 수를 popularity로 쓰고 태그·첫 이미지를 문서에 담는다")
    void postChunkUsesBandFollowerCountsAndCollections() {
        PostIndexSource photo = postSource(21L, PostType.PHOTO, List.of("곡1", "곡2"), "first.jpg");
        PostIndexSource video = postSource(22L, PostType.VIDEO, List.of(), null);
        when(postPort.findChunkForIndexing(20L, 2)).thenReturn(List.of(photo, video));

        List<PostDocument> documents = reader.loadPostChunk(20L, 2, Map.of(1L, 7L));

        PostDocument photoDocument = documents.getFirst();
        assertThat(photoDocument.getPopularity()).isEqualTo(7L);
        assertThat(photoDocument.getTags()).containsExactly("곡1", "곡2");
        assertThat(photoDocument.getThumbnailUrl()).isEqualTo("first.jpg");
        assertThat(documents.get(1).getThumbnailUrl()).isEqualTo("video-thumb.jpg");
    }

    private BandIndexSource bandSource(Long id) {
        return new BandIndexSource(id, "밴드" + id, "소개", List.of(Genre.INDIE), List.of(Region.SEOUL),
                LocalDateTime.of(2026, 1, 1, 0, 0), null);
    }

    private PerformanceIndexSource performanceSource(Long id) {
        return new PerformanceIndexSource(id, "공연" + id, "설명", Genre.INDIE, Region.SEOUL,
                LocalDate.of(2026, 12, 25), LocalTime.of(19, 0), "롤링홀", null, 1L, "밴드");
    }

    private PostIndexSource postSource(Long id, PostType type, List<String> tags, String firstMediaUrl) {
        return new PostIndexSource(id, type, "게시물" + id, "설명", "video-thumb.jpg",
                LocalDateTime.of(2026, 1, 1, 0, 0), 1L, "밴드", List.of(Genre.INDIE), List.of(Region.SEOUL), null,
                tags, firstMediaUrl);
    }
}
