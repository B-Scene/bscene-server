package com.umc.bscene.domain.search.service;

import com.umc.bscene.domain.performance.entity.Performance;
import com.umc.bscene.domain.search.document.BandDocument;
import com.umc.bscene.domain.search.document.PerformanceDocument;
import com.umc.bscene.domain.search.document.PostDocument;
import com.umc.bscene.domain.search.dto.index.PerformanceIndexSource;
import com.umc.bscene.domain.search.port.BandPort;
import com.umc.bscene.domain.search.port.FollowPort;
import com.umc.bscene.domain.search.port.PerformancePort;
import com.umc.bscene.domain.search.port.PostPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 색인용 데이터를 MySQL에서 읽어 검색 문서로 변환하는 읽기 전담 빈.
 * ES 반영(SearchIndexService)과 분리한 이유 :
 * - @Transactional은 메서드가 끝날 때까지 DB 커넥션을 점유한다
 *   → ES HTTP 호출까지 한 트랜잭션에 묶으면 ES가 느릴 때 커넥션 풀 고갈로 이어진다
 * - 같은 클래스 내부 호출은 프록시를 거치지 않아 @Transactional이 무시되므로 별도 빈이어야 한다
 * 엔티티가 아닌 완성된 Document를 반환한다 — LAZY 필드 접근(문서 변환)이
 * 영속성 컨텍스트가 살아있는 트랜잭션 안에서 끝나야 하기 때문.
 * 전체 재색인은 한 번에 전부 읽지 않고 청크(keyset) 단위로 읽는다 — 청크 순회는 SearchIndexService가 맡는다.
 */
@Component
@RequiredArgsConstructor
public class SearchIndexReader {

    private final BandPort bandPort;
    private final PerformancePort performancePort;
    private final PostPort postPort;
    private final FollowPort followPort;

    // 밴드 연쇄 재색인용 스냅숏 : 밴드 문서 + 밴드 정보를 비정규화해 담는 공연·게시물 문서
    public record BandCascadeData(
            BandDocument band,
            List<PerformanceDocument> performances,
            List<PostDocument> posts
    ) {
    }

    // ===== 전체 재색인 (청크 단위) =====
    // 청크 메서드는 호출마다 별도 읽기 트랜잭션 → 청크가 끝나면 커넥션을 반납하고 영속성 컨텍스트도 닫힌다.
    // 조회는 전부 DTO projection이라 엔티티가 관리 대상이 되지 않는다 (OSIV 요청 경로에서도 쌓이지 않음).
    // 전체 재색인이 인기순 popularity의 하루 1회 갱신 배치를 겸한다.

    // 밴드별 팔로워 수 (GROUP BY 1번) : 밴드 문서와 게시물 문서가 공유하고, 게시물 청크는 여러 밴드를 섞어 참조하므로
    // 재색인 시작 시 한 번만 집계해 재사용한다 — 엔트리 수가 팔로워가 있는 밴드 수로 한정돼 작다
    @Transactional(readOnly = true)
    public Map<Long, Long> loadFollowerCounts() {
        return followPort.countFollowersGroupedByBand();
    }

    // 밴드 청크 : id가 lastId보다 큰 밴드 size개를 문서로 변환
    @Transactional(readOnly = true)
    public List<BandDocument> loadBandChunk(long lastId, int size, Map<Long, Long> followerCounts) {
        return bandPort.findChunkForIndexing(lastId, size).stream()
                .map(source -> BandDocument.from(source, followerCounts.getOrDefault(source.id(), 0L)))
                .toList();
    }

    // 공연 청크 : 관심 등록 수는 청크 id로만 집계 → 전체 공연 수만큼의 Map을 들고 있지 않는다
    @Transactional(readOnly = true)
    public List<PerformanceDocument> loadPerformanceChunk(long lastId, int size) {
        List<PerformanceIndexSource> sources = performancePort.findActiveChunkForIndexing(lastId, size);
        Map<Long, Long> interestCounts = performancePort.countInterestsByPerformanceIds(
                sources.stream().map(PerformanceIndexSource::id).toList());

        return sources.stream()
                .map(source -> PerformanceDocument.from(source, interestCounts.getOrDefault(source.id(), 0L)))
                .toList();
    }

    // 게시물 청크 : popularity는 올린 밴드의 팔로워 수
    @Transactional(readOnly = true)
    public List<PostDocument> loadPostChunk(long lastId, int size, Map<Long, Long> followerCounts) {
        return postPort.findChunkForIndexing(lastId, size).stream()
                .map(source -> PostDocument.from(source, followerCounts.getOrDefault(source.bandId(), 0L)))
                .toList();
    }

    // ===== 이벤트 기반 단건·연쇄 색인 =====

    // 밴드 단건 색인용 : 밴드가 없으면 empty (호출부가 문서 삭제로 처리)
    @Transactional(readOnly = true)
    public Optional<BandCascadeData> loadBandCascade(Long bandId) {
        return bandPort.findById(bandId).map(band -> {
            // 밴드 팔로워 수는 밴드 문서와 소속 게시물 문서가 같은 값을 공유
            long followerCount = followPort.countFollowers(bandId);
            BandDocument bandDocument = BandDocument.from(band, followerCount);

            List<Performance> activePerformances = performancePort.findAllActiveByBandIdWithBand(bandId);
            Map<Long, Long> interestCounts = performancePort.countInterestsByPerformanceIds(
                    activePerformances.stream().map(Performance::getId).toList());
            List<PerformanceDocument> performances = activePerformances.stream()
                    .map(performance -> PerformanceDocument.from(
                            performance, interestCounts.getOrDefault(performance.getId(), 0L)))
                    .toList();

            List<PostDocument> posts = postPort.findAllByBandIdWithBandAndTags(bandId).stream()
                    .map(post -> PostDocument.from(post, followerCount))
                    .toList();

            return new BandCascadeData(bandDocument, performances, posts);
        });
    }

    // 공연 단건 색인용 : ACTIVE가 아니면(삭제·소프트삭제) empty (호출부가 문서 삭제로 처리)
    @Transactional(readOnly = true)
    public Optional<PerformanceDocument> loadPerformanceDocument(Long performanceId) {
        return performancePort.findActiveByIdWithBand(performanceId)
                .map(performance -> PerformanceDocument.from(
                        performance, performancePort.countInterests(performanceId)));
    }

    // 게시물 단건 색인용 : 없으면(삭제됨) empty (호출부가 문서 삭제로 처리)
    @Transactional(readOnly = true)
    public Optional<PostDocument> loadPostDocument(Long postId) {
        return postPort.findByIdWithBandAndTags(postId)
                .map(post -> PostDocument.from(
                        post, followPort.countFollowers(post.getBand().getId())));
    }
}
