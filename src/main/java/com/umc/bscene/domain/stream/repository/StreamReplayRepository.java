package com.umc.bscene.domain.stream.repository;

import com.umc.bscene.domain.stream.dto.ReplayDurationSum;
import com.umc.bscene.domain.stream.dto.ReplayFirstPostedAt;
import com.umc.bscene.domain.stream.entity.StreamReplay;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface StreamReplayRepository extends JpaRepository<StreamReplay, Long> {

    boolean existsByS3Key(String s3Key);

    long countByAudioStream_Id(Long audioStreamId);

    /*
     * 보관 기간 만료 삭제 대상 라이브 조회. 라이브의 첫 게시 시각(세그먼트 createdAt 최솟값)이 threshold 이하인 라이브만 뽑는다.
     * 하한 없이 조회해 삭제 실패·재시작으로 예약이 유실된 라이브도 다음 스캔에서 다시 잡힌다.
     */
    @Query("""
select new com.umc.bscene.domain.stream.dto.ReplayFirstPostedAt(r.audioStream.id, min(r.createdAt))
from StreamReplay r
group by r.audioStream.id
having min(r.createdAt) <= :threshold
""")
    List<ReplayFirstPostedAt> findFirstPostedAtOnOrBefore(@Param("threshold") LocalDateTime threshold);

    // 라이브의 전체 세그먼트를 재생 순서로 조회. mediamtx 세그먼트 파일명이 시간순이라 s3Key 오름차순 = 녹화 순서
    // 다시보기 상태와 무관하게 조회하므로 만료 삭제 전용. 재생에는 findReadySegments를 쓴다
    List<StreamReplay> findAllByAudioStream_IdOrderByS3KeyAsc(Long audioStreamId);

    // 재생용 세그먼트 조회 (재생 순서). 모든 세그먼트 업로드가 끝난(READY) 라이브만 대상이라 업로드 중·만료된 라이브는 빈 목록
    @Query("""
select r from StreamReplay r
join fetch r.audioStream a
where a.id = :audioStreamId
    and a.replayStatus = com.umc.bscene.domain.stream.enums.ReplayStatus.READY
order by r.s3Key asc
""")
    List<StreamReplay> findReadySegments(@Param("audioStreamId") Long audioStreamId);

    // 다시보기 목록의 총 재생 길이 계산용 - 라이브(audioStream)별 세그먼트 durationSec 합
    @Query("""
select new com.umc.bscene.domain.stream.dto.ReplayDurationSum(r.audioStream.id, sum(r.durationSec))
from StreamReplay r
where r.audioStream.id in :audioStreamIds
group by r.audioStream.id
""")
    List<ReplayDurationSum> sumDurationSecByAudioStreamIds(@Param("audioStreamIds") Collection<Long> audioStreamIds);

    // 원자적 증가로 동시 시청자 환경의 lost update 방지
    @Modifying
    @Query("update StreamReplay r set r.viewCount = r.viewCount + 1 where r.id = :id")
    int increaseViewCount(@Param("id") Long id);

    /*
     * 팬모드 홈 다시보기 섹션용. 장시간 라이브는 녹화가 세그먼트 여러 행으로 나뉘므로,
     * 목록에 같은 라이브가 중복 노출되지 않도록 라이브당 첫 녹화 파일(s3Key 오름차순 첫 행)만 대표로 뽑는다.
     * watchReplay가 조회수를 증가시키는 행과 동일하다.
     * 다시보기 목록 쿼리는 모두 READY 라이브만 대상으로 한다. 모든 세그먼트가 올라간 뒤에만 노출되므로
     * 세그먼트가 순서 없이 올라가도 노출 이후 대표 행(min s3Key)이 바뀌지 않아 조회수·커서가 한 행에 고정된다.
     *
     * 아래 목록 쿼리 공통: 보관 기간 만료분은 삭제 전이라도 노출하지 않는다.
     * 기준은 만료 삭제(ReplayExpirationService)와 같은 "라이브의 첫 게시 시각(세그먼트 createdAt 최솟값) > cutoff"이며,
     * 대표 행(min s3Key)의 createdAt은 첫 게시 시각과 다를 수 있어 라이브 단위로 다시 계산한다.
     * cutoff는 ReplayExpirationService.retentionCutoff(now)로 만든다.
     */
    @Query("""
select r from StreamReplay r
join fetch r.audioStream
where r.s3Key = (select min(r2.s3Key) from StreamReplay r2 where r2.audioStream.id = r.audioStream.id)
    and r.audioStream.replayStatus = com.umc.bscene.domain.stream.enums.ReplayStatus.READY
    and (select min(r3.createdAt) from StreamReplay r3 where r3.audioStream.id = r.audioStream.id) > :cutoff
    and r.audioStream.bandId in (select b.id from Band b where b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED)
order by r.id desc
""")
    List<StreamReplay> findLatestReplays(@Param("cutoff") LocalDateTime cutoff, Pageable pageable);

    // 다시보기 목록 최신순 (전체 탭). 라이브별 대표(첫 녹화 파일) 세그먼트만, id 커서 페이징
    @Query("""
select r from StreamReplay r
join fetch r.audioStream
where r.s3Key = (select min(r2.s3Key) from StreamReplay r2 where r2.audioStream.id = r.audioStream.id)
    and r.audioStream.replayStatus = com.umc.bscene.domain.stream.enums.ReplayStatus.READY
    and (select min(r3.createdAt) from StreamReplay r3 where r3.audioStream.id = r.audioStream.id) > :cutoff
    and r.audioStream.bandId in (select b.id from Band b where b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED)
    and (:cursor is null or r.id < :cursor)
order by r.id desc
""")
    List<StreamReplay> findReplayPageLatest(
            @Param("cursor") Long cursor, @Param("cutoff") LocalDateTime cutoff, Pageable pageable
    );

    // 다시보기 목록 최신순 (팔로우 탭)
    @Query("""
select r from StreamReplay r
join fetch r.audioStream
where r.s3Key = (select min(r2.s3Key) from StreamReplay r2 where r2.audioStream.id = r.audioStream.id)
    and r.audioStream.replayStatus = com.umc.bscene.domain.stream.enums.ReplayStatus.READY
    and (select min(r3.createdAt) from StreamReplay r3 where r3.audioStream.id = r.audioStream.id) > :cutoff
    and r.audioStream.bandId in :bandIds
    and (:cursor is null or r.id < :cursor)
order by r.id desc
""")
    List<StreamReplay> findReplayPageLatestByBandIds(
            @Param("bandIds") List<Long> bandIds, @Param("cursor") Long cursor,
            @Param("cutoff") LocalDateTime cutoff, Pageable pageable
    );

    // 다시보기 목록 인기순 (전체 탭). (viewCount, id) 복합 keyset으로 동률 정렬 안정성 보장
    @Query("""
select r from StreamReplay r
join fetch r.audioStream
where r.s3Key = (select min(r2.s3Key) from StreamReplay r2 where r2.audioStream.id = r.audioStream.id)
    and r.audioStream.replayStatus = com.umc.bscene.domain.stream.enums.ReplayStatus.READY
    and (select min(r3.createdAt) from StreamReplay r3 where r3.audioStream.id = r.audioStream.id) > :cutoff
    and r.audioStream.bandId in (select b.id from Band b where b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED)
    and (:cursor is null
        or r.viewCount < :cursorViewCount
        or (r.viewCount = :cursorViewCount and r.id < :cursor))
order by r.viewCount desc, r.id desc
""")
    List<StreamReplay> findReplayPagePopular(
            @Param("cursorViewCount") Long cursorViewCount, @Param("cursor") Long cursor,
            @Param("cutoff") LocalDateTime cutoff, Pageable pageable
    );

    // 다시보기 목록 인기순 (팔로우 탭)
    @Query("""
select r from StreamReplay r
join fetch r.audioStream
where r.s3Key = (select min(r2.s3Key) from StreamReplay r2 where r2.audioStream.id = r.audioStream.id)
    and r.audioStream.replayStatus = com.umc.bscene.domain.stream.enums.ReplayStatus.READY
    and (select min(r3.createdAt) from StreamReplay r3 where r3.audioStream.id = r.audioStream.id) > :cutoff
    and r.audioStream.bandId in :bandIds
    and (:cursor is null
        or r.viewCount < :cursorViewCount
        or (r.viewCount = :cursorViewCount and r.id < :cursor))
order by r.viewCount desc, r.id desc
""")
    List<StreamReplay> findReplayPagePopularByBandIds(
            @Param("bandIds") List<Long> bandIds,
            @Param("cursorViewCount") Long cursorViewCount, @Param("cursor") Long cursor,
            @Param("cutoff") LocalDateTime cutoff, Pageable pageable
    );
}
