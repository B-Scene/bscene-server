package com.umc.bscene.domain.post.repository;

import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import com.umc.bscene.domain.band.annotation.IncludesPendingBands;
import com.umc.bscene.domain.post.dto.PostBandGenre;
import com.umc.bscene.domain.post.dto.PostBandRegion;
import com.umc.bscene.domain.post.dto.PostIndexRow;
import com.umc.bscene.domain.post.dto.PostMediaUrl;
import com.umc.bscene.domain.post.dto.PostTagName;
import com.umc.bscene.domain.post.dto.BandLatestActivity;
import com.umc.bscene.domain.post.entity.Post;
import com.umc.bscene.domain.post.entity.PostMedia;
import com.umc.bscene.domain.post.entity.PostTag;
import com.umc.bscene.domain.post.enums.PostType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PostRepository extends JpaRepository<Post, Long> {

    List<Post> findByBand_IdAndIdLessThanOrderByIdDesc(Long bandId, Long cursor, Pageable pageable);

    List<Post> findByBand_IdAndTypeAndIdLessThanOrderByIdDesc(Long bandId, PostType type, Long cursor, Pageable pageable);

    // 후보 밴드 중 최근 활동(포스트 작성) 이력이 있는 밴드 id만 추려서 N+1 조회를 피함
    @Query("SELECT DISTINCT p.band.id FROM Post p WHERE p.band.id IN :bandIds AND p.createdAt >= :since")
    @IncludesPendingBands(reason = "게시물은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    List<Long> findBandIdsWithRecentPost(@Param("bandIds") List<Long> bandIds, @Param("since") LocalDateTime since);

    // 후보 밴드별 가장 최근 포스트 작성일시 (추천 동점자 정렬용 tie-breaker)
    @Query("SELECT new com.umc.bscene.domain.post.dto.BandLatestActivity(p.band.id, MAX(p.createdAt)) " +
            "FROM Post p WHERE p.band.id IN :bandIds GROUP BY p.band.id")
    @IncludesPendingBands(reason = "게시물은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    List<BandLatestActivity> findLatestActivityAtByBandIds(@Param("bandIds") List<Long> bandIds);

    // FanHomeAdapter에서 사용 : 팔로우한 밴드 소식을 id 커서 기반 최신순으로 조회 (홈 미리보기 + 전체조회 공용, 밴드 정보 fetch join)
    // 첫 페이지는 cursor에 Long.MAX_VALUE를 넘겨 상위부터 조회 (id < :cursor 를 깨끗한 인덱스 range seek로 유지)
    @Query("SELECT p FROM Post p JOIN FETCH p.band b " +
            "WHERE b.id IN :bandIds " +
            "AND b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED " +
            "AND p.id < :cursor " +
            "ORDER BY p.id DESC")
    List<Post> findNewsByBandIds(
            @Param("bandIds") List<Long> bandIds,
            @Param("cursor") Long cursor,
            Pageable pageable
    );

    // FanHomeAdapter에서 사용 : 여러 포스트의 미디어를 한 번에 조회 (sortOrder asc → 포스트별 첫 이미지 판별)
    @Query("SELECT m FROM PostMedia m WHERE m.post.id IN :postIds ORDER BY m.sortOrder ASC")
    List<PostMedia> findMediaByPostIds(@Param("postIds") List<Long> postIds);

    // FanHomeAdapter에서 사용 : 여러 포스트의 태그를 한 번에 조회
    @Query("SELECT t FROM PostTag t WHERE t.post.id IN :postIds")
    List<PostTag> findTagsByPostIds(@Param("postIds") List<Long> postIds);

    // SearchAdapter에서 사용 : 검색 전체 재색인 청크 조회 (id keyset 페이징, 스칼라 + 밴드 비정규화 필드만 DTO projection, 검수 통과 밴드만)
    // 컬렉션(tagList)을 fetch join하면 LIMIT이 메모리 페이징(HHH90003004)으로 바뀌므로 태그·미디어는 아래 IN 조회로 따로 읽는다
    @Query("SELECT new com.umc.bscene.domain.post.dto.PostIndexRow(" +
            "p.id, p.type, p.title, p.description, p.thumbnailUrl, p.createdAt, " +
            "b.id, b.name, b.profileImageUrl) " +
            "FROM Post p JOIN p.band b " +
            "WHERE b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED " +
            "AND p.id > :lastId " +
            "ORDER BY p.id ASC")
    List<PostIndexRow> findIndexChunk(@Param("lastId") Long lastId, Pageable pageable);

    // SearchAdapter에서 사용 : 재색인 청크 게시물들의 태그명 일괄 조회 (등록 순)
    @Query("SELECT new com.umc.bscene.domain.post.dto.PostTagName(t.post.id, t.tagName) " +
            "FROM PostTag t WHERE t.post.id IN :postIds ORDER BY t.id ASC")
    List<PostTagName> findTagNamesByPostIds(@Param("postIds") List<Long> postIds);

    // SearchAdapter에서 사용 : 재색인 청크 게시물들의 밴드 장르 일괄 조회
    @IncludesPendingBands(reason = "검수 통과 밴드의 게시물만 읽은 청크의 id로 조회한다")
    @Query("SELECT new com.umc.bscene.domain.post.dto.PostBandGenre(p.id, g) " +
            "FROM Post p JOIN p.band b JOIN b.genres g WHERE p.id IN :postIds")
    List<PostBandGenre> findBandGenresByPostIds(@Param("postIds") List<Long> postIds);

    // SearchAdapter에서 사용 : 재색인 청크 게시물들의 밴드 지역 일괄 조회
    @IncludesPendingBands(reason = "검수 통과 밴드의 게시물만 읽은 청크의 id로 조회한다")
    @Query("SELECT new com.umc.bscene.domain.post.dto.PostBandRegion(p.id, r) " +
            "FROM Post p JOIN p.band b JOIN b.regions r WHERE p.id IN :postIds")
    List<PostBandRegion> findBandRegionsByPostIds(@Param("postIds") List<Long> postIds);

    // SearchAdapter에서 사용 : 재색인 청크 게시물들의 미디어 URL 일괄 조회 (sortOrder asc → 게시물별 첫 행이 첫 이미지)
    @Query("SELECT new com.umc.bscene.domain.post.dto.PostMediaUrl(m.post.id, m.mediaUrl) " +
            "FROM PostMedia m WHERE m.post.id IN :postIds ORDER BY m.sortOrder ASC, m.id ASC")
    List<PostMediaUrl> findMediaUrlsByPostIds(@Param("postIds") List<Long> postIds);

    // SearchAdapter에서 사용 : 검색 단건 색인용 (band·tags fetch join, 검수 통과 밴드만)
    @Query("SELECT p FROM Post p JOIN FETCH p.band b LEFT JOIN FETCH p.tagList " +
            "WHERE p.id = :id " +
            "AND b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED")
    Optional<Post> findByIdWithBandAndTags(@Param("id") Long id);

    // SearchAdapter에서 사용 : 밴드 정보 변경 시 연쇄 재색인용 (band·tags fetch join, 검수 통과 밴드만)
    @Query("SELECT DISTINCT p FROM Post p JOIN FETCH p.band b LEFT JOIN FETCH p.tagList " +
            "WHERE b.id = :bandId " +
            "AND b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED")
    List<Post> findAllByBandIdWithBandAndTags(@Param("bandId") Long bandId);

    // 게시물 삭제와 댓글·좋아요 작성/삭제가 겹치지 않게 게시물 행을 잠근다 (SELECT ... FOR UPDATE)
    // 겹치면 삭제 쪽 FK 위반, 이미 지워진 행 재삭제 등으로 500이 난다.
    // 공유 잠금(FOR SHARE)은 테스트 DB(H2)가 지원하지 않아 쓰기 잠금으로 통일했다 (트랜잭션이 짧아 대기는 짧다)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Post p WHERE p.id = :id")
    @IncludesPendingBands(reason = "잠금용 조회 - 밴드 멤버 검증은 각 서비스에서 한다")
    Optional<Post> findByIdForUpdate(@Param("id") Long id);
}
