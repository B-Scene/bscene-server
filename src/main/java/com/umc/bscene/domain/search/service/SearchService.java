package com.umc.bscene.domain.search.service;

import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.SortOrder;
import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.search.document.BandDocument;
import com.umc.bscene.domain.search.document.PerformanceDocument;
import com.umc.bscene.domain.search.document.PostDocument;
import com.umc.bscene.domain.search.dto.response.ExploreSearchResponse;
import com.umc.bscene.domain.search.dto.response.ExploreSearchResponse.BandItem;
import com.umc.bscene.domain.search.dto.response.ExploreSearchResponse.PerformanceItem;
import com.umc.bscene.domain.search.dto.response.ExploreSearchResponse.SearchSection;
import com.umc.bscene.domain.search.dto.response.ExploreSearchResponse.PostItem;
import com.umc.bscene.domain.search.enums.SearchSortType;
import com.umc.bscene.domain.search.enums.SearchType;
import com.umc.bscene.domain.search.exception.SearchException;
import com.umc.bscene.domain.search.port.FollowPort;
import com.umc.bscene.domain.search.response.code.SearchErrorCode;
import com.umc.bscene.domain.search.util.SearchCursor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 탐색 통합검색.
 * - 검색어(must, multi_match)는 필수, 장르·지역(filter, term)은 선택
 * - 정렬 : 정확도 = _score → 날짜 → docId / 인기 = popularity → _score → docId
 *   — 결정적 정렬이라 search_after 커서의 전제가 된다
 * - should 가점 : 구문 일치(match_phrase) + 완전 일치(term, raw) 문서를 상위로
 * - ALL : 섹션별 상위 SECTION_SIZE개 (multiSearch 한 번)
 * - 단일 타입 : search_after 커서 기반 무한스크롤 (size+1개 조회로 hasNext 판정)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchService {

    private static final int SECTION_SIZE = 3;      // 통합 모드 섹션별 표시 개수
    private static final int MAX_PAGE_SIZE = 30;    // 단일 모드 페이지 크기 상한

    // 더미 밴드 경계 : 운영 DB 시드 기준으로 이 값 이하 band id는 전부 더미 밴드 (withDummy=false 필터의 기준)
    private static final long DUMMY_BAND_MAX_ID = 474;

    // 타입별 검색 대상 필드와 가중치 (제목·이름 > 밴드명·태그 > 장소·설명)
    // 오타 허용(fuzziness)은 제목·밴드명·장소에만 적용 —
    // 태그(의도적 키워드라 정확성이 생명)·설명(어휘가 많아 오매칭 증가)은 정확 매칭만
    private static final List<String> BAND_FUZZY_FIELDS = List.of("name^3");
    private static final List<String> BAND_EXACT_FIELDS = List.of("description");
    private static final List<String> PERFORMANCE_FUZZY_FIELDS = List.of("title^3", "bandName^2", "venue");
    private static final List<String> PERFORMANCE_EXACT_FIELDS = List.of("description");
    private static final List<String> POST_FUZZY_FIELDS = List.of("title^3", "bandName^2");
    private static final List<String> POST_EXACT_FIELDS = List.of("tags^2", "description");

    // 접두어(부분 입력) 검색 : "블루" → 블루문. edge_ngram(2~10자)으로 색인된 서브필드 (가중치 없음 — 완성어 매칭보다 항상 아래)
    private static final List<String> BAND_PREFIX_FIELDS = List.of("name.prefix");
    private static final List<String> PERFORMANCE_PREFIX_FIELDS = List.of("title.prefix", "bandName.prefix");
    private static final List<String> POST_PREFIX_FIELDS = List.of("title.prefix", "bandName.prefix");

    private final ElasticsearchOperations elasticsearchOperations;
    private final FollowPort followPort;
    private final RecentSearchService recentSearchService;

    public ExploreSearchResponse search(
            Long userId, String keyword, SearchType type, SearchSortType sort,
            List<Genre> genres, List<Region> regions, boolean withDummy, String cursor, int size
    ) {
        if (keyword == null || keyword.isBlank()) {
            throw new SearchException(SearchErrorCode.KEYWORD_REQUIRED);
        }
        String trimmed = keyword.trim();

        try {
            ExploreSearchResponse response = switch (type) {
                case ALL -> searchAll(userId, trimmed, sort, genres, regions, withDummy);
                case BAND -> searchBandsOnly(userId, trimmed, sort, genres, regions, withDummy, cursor, size);
                case PERFORMANCE -> searchPerformancesOnly(trimmed, sort, genres, regions, withDummy, cursor, size);
                case POST -> searchPostsOnly(trimmed, sort, genres, regions, withDummy, cursor, size);
            };
            // 커서 없는 첫 페이지만 "새로운 검색" — 무한스크롤 다음 페이지 요청은 기록하지 않는다
            if (cursor == null || cursor.isBlank()) {
                recordRecentSearch(userId, trimmed);
            }
            return response;
        } catch (SearchException e) {
            throw e;    // 잘못된 커서(400) 등 의도된 예외는 그대로 전달
        } catch (RuntimeException e) {
            // ES 연결 실패 등 검색 인프라 장애를 503으로 격리 (검색만 실패하고 서비스는 유지)
            log.error("검색 실패 - keyword: {}, type: {}", trimmed, type, e);
            throw new SearchException(SearchErrorCode.SEARCH_UNAVAILABLE);
        }
    }

    // 최근 검색어 기록은 부가 기능 — 실패(동시 검색 유니크 충돌 등)해도 검색 응답은 정상 반환
    private void recordRecentSearch(Long userId, String keyword) {
        try {
            recentSearchService.record(userId, keyword);
        } catch (RuntimeException e) {
            log.warn("최근 검색어 기록 실패 - userId: {}, keyword: {}", userId, keyword, e);
        }
    }

    // 통합 모드 : 쿼리 3개를 multiSearch(_msearch) 한 번으로 실행, 섹션별 상위 SECTION_SIZE개 + 전체 건수 합산
    private ExploreSearchResponse searchAll(Long userId, String keyword, SearchSortType sort, List<Genre> genres, List<Region> regions, boolean withDummy) {
        NativeQuery bandQuery = buildQuery(keyword, BAND_FUZZY_FIELDS, BAND_EXACT_FIELDS, BAND_PREFIX_FIELDS,
                "name", genres, regions, withDummy, "createdAt", sort, SECTION_SIZE, null);
        NativeQuery performanceQuery = buildQuery(keyword, PERFORMANCE_FUZZY_FIELDS, PERFORMANCE_EXACT_FIELDS, PERFORMANCE_PREFIX_FIELDS,
                "title", genres, regions, withDummy, "performanceDate", sort, SECTION_SIZE, null);
        NativeQuery postQuery = buildQuery(keyword, POST_FUZZY_FIELDS, POST_EXACT_FIELDS, POST_PREFIX_FIELDS,
                "title", genres, regions, withDummy, "uploadedAt", sort, SECTION_SIZE, null);

        List<SearchHits<?>> results = elasticsearchOperations.multiSearch(
                List.of(bandQuery, performanceQuery, postQuery),
                List.of(BandDocument.class, PerformanceDocument.class, PostDocument.class)
        );

        @SuppressWarnings("unchecked")
        SearchHits<BandDocument> bandHits = (SearchHits<BandDocument>) results.get(0);
        @SuppressWarnings("unchecked")
        SearchHits<PerformanceDocument> performanceHits = (SearchHits<PerformanceDocument>) results.get(1);
        @SuppressWarnings("unchecked")
        SearchHits<PostDocument> postHits = (SearchHits<PostDocument>) results.get(2);

        long totalCount = bandHits.getTotalHits() + performanceHits.getTotalHits() + postHits.getTotalHits();

        return new ExploreSearchResponse(
                totalCount,
                SearchType.ALL,
                toBandSection(userId, contentsOf(bandHits.getSearchHits()), bandHits.getTotalHits()),
                toPerformanceSection(contentsOf(performanceHits.getSearchHits()), performanceHits.getTotalHits()),
                toPostSection(contentsOf(postHits.getSearchHits()), postHits.getTotalHits()),
                null,
                null
        );
    }

    // 단일 모드 : 밴드만 커서 기반 무한스크롤
    private ExploreSearchResponse searchBandsOnly(Long userId, String keyword, SearchSortType sort, List<Genre> genres, List<Region> regions, boolean withDummy, String cursor, int size) {
        int pageSize = clampSize(size);
        NativeQuery query = buildQuery(keyword, BAND_FUZZY_FIELDS, BAND_EXACT_FIELDS, BAND_PREFIX_FIELDS,
                "name", genres, regions, withDummy, "createdAt", sort, pageSize + 1, SearchCursor.decode(cursor, sort));
        CursorSlice<BandDocument> slice = searchSlice(query, BandDocument.class, pageSize, sort);

        return new ExploreSearchResponse(
                slice.totalHits(), SearchType.BAND,
                toBandSection(userId, slice.contents(), slice.totalHits()), null, null,
                slice.nextCursor(), slice.hasNext()
        );
    }

    // 단일 모드 : 공연만 커서 기반 무한스크롤
    private ExploreSearchResponse searchPerformancesOnly(String keyword, SearchSortType sort, List<Genre> genres, List<Region> regions, boolean withDummy, String cursor, int size) {
        int pageSize = clampSize(size);
        NativeQuery query = buildQuery(keyword, PERFORMANCE_FUZZY_FIELDS, PERFORMANCE_EXACT_FIELDS, PERFORMANCE_PREFIX_FIELDS,
                "title", genres, regions, withDummy, "performanceDate", sort, pageSize + 1, SearchCursor.decode(cursor, sort));
        CursorSlice<PerformanceDocument> slice = searchSlice(query, PerformanceDocument.class, pageSize, sort);

        return new ExploreSearchResponse(
                slice.totalHits(), SearchType.PERFORMANCE,
                null, toPerformanceSection(slice.contents(), slice.totalHits()), null,
                slice.nextCursor(), slice.hasNext()
        );
    }

    // 단일 모드 : 게시물(영상/사진/글)만 커서 기반 무한스크롤
    private ExploreSearchResponse searchPostsOnly(String keyword, SearchSortType sort, List<Genre> genres, List<Region> regions, boolean withDummy, String cursor, int size) {
        int pageSize = clampSize(size);
        NativeQuery query = buildQuery(keyword, POST_FUZZY_FIELDS, POST_EXACT_FIELDS, POST_PREFIX_FIELDS,
                "title", genres, regions, withDummy, "uploadedAt", sort, pageSize + 1, SearchCursor.decode(cursor, sort));
        CursorSlice<PostDocument> slice = searchSlice(query, PostDocument.class, pageSize, sort);

        return new ExploreSearchResponse(
                slice.totalHits(), SearchType.POST,
                null, null, toPostSection(slice.contents(), slice.totalHits()),
                slice.nextCursor(), slice.hasNext()
        );
    }

    /**
     * 타입 공통 쿼리 조립 (Kibana 실습에서 검증한 최종 쿼리의 자바 번역).
     * must   : multi_match — 검색어를 타입별 필드·가중치로 매칭 (점수 계산)
     * should : match_phrase(구문 일치) + term(raw 완전 일치) 가점 → 더 비슷한 제목이 위로
     * filter : 장르·지역 선택 시(복수 선택 가능) + withDummy=false 시 더미 밴드 경계 초과 id만 (점수 무관, 캐싱)
     * sort   : 정확도 = _score → 날짜 → docId / 인기 = popularity → _score → docId — search_after가 요구하는 결정적 정렬
     */
    private NativeQuery buildQuery(
            String keyword, List<String> fuzzyFields, List<String> exactFields, List<String> prefixFields,
            String titleField, List<Genre> genres, List<Region> regions, boolean withDummy, String dateSortField, SearchSortType sort,
            int size, List<Object> searchAfter
    ) {
        var builder = NativeQuery.builder()
                .withQuery(q -> q.bool(b -> {
                    // must : 세 조 중 하나라도 매칭되면 결과 포함 (minimum_should_match 1)
                    //  - 오타 허용 조 : 제목·밴드명·장소. AUTO = 길이별 편집거리(2자 이하 0, 3~5자 1, 6자+ 2),
                    //    prefixLength 1 = 첫 글자 정확 일치 강제 (텀 사전 스캔 비용 절감 + 오매칭 방지)
                    //  - 정확 매칭 조 : 태그·설명 (오타 허용 시 오매칭이 이득보다 큼)
                    //  - 접두어 조 : 부분 입력("블루" → 블루문). 오타 허용 없음 (조각 텀에 fuzzy까지 걸면 오매칭 폭발)
                    b.must(m -> m.bool(inner -> inner
                            .should(s -> s.multiMatch(mm -> mm.query(keyword).fields(fuzzyFields)
                                    .fuzziness("AUTO").prefixLength(1)))
                            .should(s -> s.multiMatch(mm -> mm.query(keyword).fields(exactFields)))
                            .should(s -> s.multiMatch(mm -> mm.query(keyword).fields(prefixFields)))
                            .minimumShouldMatch("1")));
                    b.should(s -> s.matchPhrase(mp -> mp.field(titleField).query(keyword)));
                    b.should(s -> s.term(t -> t.field(titleField + ".raw").value(keyword)));
                    // 장르·지역은 복수 선택. 같은 필터 안에서는 "고른 것 중 하나라도 해당"(OR),
                    // 장르 필터와 지역 필터 사이는 "둘 다 만족"(AND)
                    // 밴드·게시물은 문서에 장르·지역이 여러 개, 공연은 하나씩 들어 있지만 terms 는 양쪽 모두 같은 방식으로 걸러 낸다
                    List<FieldValue> genreValues = toFilterValues(genres);
                    if (!genreValues.isEmpty()) {
                        b.filter(f -> f.terms(t -> t.field("genre").terms(v -> v.value(genreValues))));
                    }
                    List<FieldValue> regionValues = toFilterValues(regions);
                    if (!regionValues.isEmpty()) {
                        b.filter(f -> f.terms(t -> t.field("region").terms(v -> v.value(regionValues))));
                    }
                    // withDummy=false : 더미 밴드 제외 (경계 초과 id만) — 세 인덱스 모두 bandId 필드를 가져
                    // 밴드 섹션뿐 아니라 더미 밴드의 공연·게시물도 함께 걸러진다
                    if (!withDummy) {
                        b.filter(f -> f.range(r -> r.number(n -> n.field("bandId").gt((double) DUMMY_BAND_MAX_ID))));
                    }
                    return b;
                }));

        // 정렬 : 모드별 1·2순위 + 공통 tie-breaker docId(PK 내림차순 ≈ 최신순 겸용)
        //  - 인기순 2순위가 score인 이유 : 팔로워 0~N 동점 구간이 넓어서, 동점 안에서는 관련도가 순서를 결정해야 품질 유지
        if (sort == SearchSortType.POPULAR) {
            builder.withSort(s -> s.field(f -> f.field("popularity").order(SortOrder.Desc)))
                    .withSort(s -> s.score(sc -> sc.order(SortOrder.Desc)));
        } else {
            builder.withSort(s -> s.score(sc -> sc.order(SortOrder.Desc)))
                    .withSort(s -> s.field(f -> f.field(dateSortField).order(SortOrder.Desc)));
        }
        builder.withSort(s -> s.field(f -> f.field("docId").order(SortOrder.Desc)))
                .withPageable(PageRequest.of(0, size))
                .withTrackTotalHits(true);  // "검색 결과 N개" 표시용 total을 1만 건 상한 없이 정확하게

        if (searchAfter != null) {
            builder.withSearchAfter(searchAfter);   // 커서 지점 다음부터 조회
        }
        return builder.build();
    }

    // size+1개를 조회해 hasNext를 판정하고, 마지막 문서의 정렬값으로 다음 커서를 만든다
    private <T> CursorSlice<T> searchSlice(NativeQuery query, Class<T> documentClass, int pageSize, SearchSortType sort) {
        SearchHits<T> hits = elasticsearchOperations.search(query, documentClass);
        List<SearchHit<T>> searchHits = hits.getSearchHits();

        boolean hasNext = searchHits.size() > pageSize;
        List<SearchHit<T>> pageHits = hasNext ? searchHits.subList(0, pageSize) : searchHits;
        String nextCursor = hasNext
                ? SearchCursor.encode(pageHits.get(pageHits.size() - 1).getSortValues(), sort)
                : null;

        return new CursorSlice<>(hits.getTotalHits(), contentsOf(pageHits), hasNext, nextCursor);
    }

    private record CursorSlice<T>(long totalHits, List<T> contents, boolean hasNext, String nextCursor) {
    }

    // 밴드 섹션 조립 : ES 결과(무엇이 검색됐나) + MySQL 팔로우 여부(나와의 관계) 하이브리드
    private SearchSection<BandItem> toBandSection(Long userId, List<BandDocument> documents, long totalHits) {
        List<Long> bandIds = documents.stream().map(BandDocument::getId).toList();
        Set<Long> followingBandIds = Set.copyOf(followPort.findFollowingBandIds(userId, bandIds));

        List<BandItem> items = documents.stream()
                .map(document -> BandItem.from(document, followingBandIds))
                .toList();
        return new SearchSection<>(totalHits, items);
    }

    private SearchSection<PerformanceItem> toPerformanceSection(List<PerformanceDocument> documents, long totalHits) {
        return new SearchSection<>(totalHits, documents.stream().map(PerformanceItem::from).toList());
    }

    private SearchSection<PostItem> toPostSection(List<PostDocument> documents, long totalHits) {
        return new SearchSection<>(totalHits, documents.stream().map(PostItem::from).toList());
    }

    private static <T> List<T> contentsOf(List<SearchHit<T>> searchHits) {
        return searchHits.stream().map(SearchHit::getContent).toList();
    }

    private int clampSize(int size) {
        return Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
    }

    // 필터로 고른 값(장르·지역)을 ES terms 필터 값으로 바꾼다. 선택하지 않았으면 빈 목록 → 필터를 걸지 않는다
    // 같은 값을 여러 번 보내도 한 번만 쓴다
    static List<FieldValue> toFilterValues(List<? extends Enum<?>> selected) {
        if (selected == null) {
            return List.of();
        }
        return selected.stream()
                .filter(Objects::nonNull)
                .map(Enum::name)
                .distinct()
                .map(FieldValue::of)
                .toList();
    }
}
