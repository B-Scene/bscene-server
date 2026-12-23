package com.umc.bscene.domain.search.service;

import com.umc.bscene.domain.search.document.BandDocument;
import com.umc.bscene.domain.search.document.PerformanceDocument;
import com.umc.bscene.domain.search.document.PostDocument;
import com.umc.bscene.domain.search.repository.BandSearchRepository;
import com.umc.bscene.domain.search.repository.PerformanceSearchRepository;
import com.umc.bscene.domain.search.repository.PostSearchRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;

import java.util.List;
import java.util.Map;

import static com.umc.bscene.domain.search.service.SearchIndexService.REINDEX_CHUNK_SIZE;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 전체 재색인 청크 루프 검증 (#303).
 * - lastId keyset 커서로 청크를 이어 읽고 청크마다 saveAll
 * - 첫 청크를 읽은 뒤에 인덱스를 재생성 (DB 읽기 실패 시 기존 인덱스 보존)
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("검색 전체 재색인 청크 루프")
class SearchIndexServiceReindexTest {

    private static final Map<Long, Long> FOLLOWER_COUNTS = Map.of(1L, 10L);

    @Mock
    private SearchIndexReader searchIndexReader;
    @Mock
    private BandSearchRepository bandSearchRepository;
    @Mock
    private PerformanceSearchRepository performanceSearchRepository;
    @Mock
    private PostSearchRepository postSearchRepository;
    @Mock
    private ElasticsearchOperations elasticsearchOperations;
    @Mock
    private IndexOperations bandIndexOps;
    @Mock
    private IndexOperations performanceIndexOps;
    @Mock
    private IndexOperations postIndexOps;

    private SearchIndexService service;

    @BeforeEach
    void setUp() {
        service = new SearchIndexService(searchIndexReader, bandSearchRepository,
                performanceSearchRepository, postSearchRepository, elasticsearchOperations);

        lenient().when(elasticsearchOperations.indexOps(BandDocument.class)).thenReturn(bandIndexOps);
        lenient().when(elasticsearchOperations.indexOps(PerformanceDocument.class)).thenReturn(performanceIndexOps);
        lenient().when(elasticsearchOperations.indexOps(PostDocument.class)).thenReturn(postIndexOps);
        lenient().when(bandIndexOps.exists()).thenReturn(true);
        lenient().when(performanceIndexOps.exists()).thenReturn(true);
        lenient().when(postIndexOps.exists()).thenReturn(true);

        // 기본값 : 데이터 없음 (각 테스트가 필요한 청크만 덮어쓴다)
        lenient().when(searchIndexReader.loadFollowerCounts()).thenReturn(FOLLOWER_COUNTS);
        lenient().when(searchIndexReader.loadBandChunk(anyLong(), anyInt(), any())).thenReturn(List.of());
        lenient().when(searchIndexReader.loadPerformanceChunk(anyLong(), anyInt())).thenReturn(List.of());
        lenient().when(searchIndexReader.loadPostChunk(anyLong(), anyInt(), any())).thenReturn(List.of());
    }

    @Test
    @DisplayName("마지막 문서 id를 다음 청크의 lastId로 넘기며 빈 청크가 나올 때까지 청크마다 saveAll한다")
    void readsChunksByKeysetAndSavesEachChunk() {
        List<BandDocument> firstChunk = List.of(band(1L), band(4L));
        List<BandDocument> secondChunk = List.of(band(9L));
        when(searchIndexReader.loadBandChunk(0L, REINDEX_CHUNK_SIZE, FOLLOWER_COUNTS)).thenReturn(firstChunk);
        when(searchIndexReader.loadBandChunk(4L, REINDEX_CHUNK_SIZE, FOLLOWER_COUNTS)).thenReturn(secondChunk);

        List<PerformanceDocument> performanceChunk = List.of(performance(7L));
        when(searchIndexReader.loadPerformanceChunk(0L, REINDEX_CHUNK_SIZE)).thenReturn(performanceChunk);

        List<PostDocument> postChunk = List.of(post(3L), post(8L));
        when(searchIndexReader.loadPostChunk(0L, REINDEX_CHUNK_SIZE, FOLLOWER_COUNTS)).thenReturn(postChunk);

        service.reindexAll();

        InOrder bandOrder = inOrder(searchIndexReader, bandSearchRepository);
        bandOrder.verify(searchIndexReader).loadBandChunk(0L, REINDEX_CHUNK_SIZE, FOLLOWER_COUNTS);
        bandOrder.verify(bandSearchRepository).saveAll(firstChunk);
        bandOrder.verify(searchIndexReader).loadBandChunk(4L, REINDEX_CHUNK_SIZE, FOLLOWER_COUNTS);
        bandOrder.verify(bandSearchRepository).saveAll(secondChunk);
        bandOrder.verify(searchIndexReader).loadBandChunk(9L, REINDEX_CHUNK_SIZE, FOLLOWER_COUNTS);
        verify(searchIndexReader, times(3)).loadBandChunk(anyLong(), anyInt(), any());

        verify(performanceSearchRepository).saveAll(performanceChunk);
        verify(searchIndexReader).loadPerformanceChunk(7L, REINDEX_CHUNK_SIZE);
        verify(postSearchRepository).saveAll(postChunk);
        verify(searchIndexReader).loadPostChunk(8L, REINDEX_CHUNK_SIZE, FOLLOWER_COUNTS);
    }

    @Test
    @DisplayName("첫 청크를 읽은 다음에 인덱스를 지우고 재생성한다")
    void recreatesIndexAfterFirstChunkIsRead() {
        List<BandDocument> firstChunk = List.of(band(1L));
        when(searchIndexReader.loadBandChunk(0L, REINDEX_CHUNK_SIZE, FOLLOWER_COUNTS)).thenReturn(firstChunk);

        service.reindexAll();

        InOrder order = inOrder(searchIndexReader, bandIndexOps, bandSearchRepository);
        order.verify(searchIndexReader).loadBandChunk(0L, REINDEX_CHUNK_SIZE, FOLLOWER_COUNTS);
        order.verify(bandIndexOps).delete();
        order.verify(bandIndexOps).createWithMapping();
        order.verify(bandSearchRepository).saveAll(firstChunk);
    }

    @Test
    @DisplayName("첫 청크 DB 읽기가 실패하면 기존 인덱스를 지우지 않는다")
    void keepsExistingIndexWhenFirstChunkReadFails() {
        when(searchIndexReader.loadBandChunk(0L, REINDEX_CHUNK_SIZE, FOLLOWER_COUNTS))
                .thenThrow(new DataAccessResourceFailureException("DB 연결 실패"));

        assertThatThrownBy(() -> service.reindexAll())
                .isInstanceOf(DataAccessResourceFailureException.class);

        verify(elasticsearchOperations, never()).indexOps(any(Class.class));
        verifyNoInteractions(bandIndexOps, performanceIndexOps, postIndexOps,
                bandSearchRepository, performanceSearchRepository, postSearchRepository);
    }

    @Test
    @DisplayName("공연 첫 청크 읽기가 실패하면 이미 끝난 밴드 인덱스는 두고 공연·게시물 인덱스는 건드리지 않는다")
    void keepsLaterIndexesWhenTheirFirstChunkReadFails() {
        when(searchIndexReader.loadPerformanceChunk(0L, REINDEX_CHUNK_SIZE))
                .thenThrow(new DataAccessResourceFailureException("DB 연결 실패"));

        assertThatThrownBy(() -> service.reindexAll())
                .isInstanceOf(DataAccessResourceFailureException.class);

        verify(bandIndexOps).createWithMapping();
        verifyNoInteractions(performanceIndexOps, postIndexOps);
    }

    @Test
    @DisplayName("데이터가 없으면 인덱스만 비우고 saveAll은 호출하지 않는다")
    void recreatesEmptyIndexesWhenNoData() {
        service.reindexAll();

        verify(bandIndexOps).delete();
        verify(bandIndexOps).createWithMapping();
        verify(performanceIndexOps).createWithMapping();
        verify(postIndexOps).createWithMapping();
        verifyNoInteractions(bandSearchRepository, performanceSearchRepository, postSearchRepository);
    }

    @Test
    @DisplayName("팔로워 수는 한 번만 집계해 밴드·게시물 청크 로딩에 같은 Map을 넘긴다")
    void loadsFollowerCountsOnceAndSharesThem() {
        service.reindexAll();

        verify(searchIndexReader, times(1)).loadFollowerCounts();
        verify(searchIndexReader).loadBandChunk(eq(0L), eq(REINDEX_CHUNK_SIZE), same(FOLLOWER_COUNTS));
        verify(searchIndexReader).loadPostChunk(eq(0L), eq(REINDEX_CHUNK_SIZE), same(FOLLOWER_COUNTS));
    }

    private BandDocument band(Long id) {
        return BandDocument.builder().id(id).build();
    }

    private PerformanceDocument performance(Long id) {
        return PerformanceDocument.builder().id(id).build();
    }

    private PostDocument post(Long id) {
        return PostDocument.builder().id(id).build();
    }
}
