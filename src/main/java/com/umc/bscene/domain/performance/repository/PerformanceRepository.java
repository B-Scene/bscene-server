package com.umc.bscene.domain.performance.repository;

import com.umc.bscene.domain.band.annotation.IncludesPendingBands;
import com.umc.bscene.domain.performance.entity.Performance;
import com.umc.bscene.domain.performance.enums.PerformanceStatus;
import com.umc.bscene.domain.search.dto.index.PerformanceIndexSource;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

public interface PerformanceRepository extends JpaRepository<Performance, Long> {

    List<Performance> findByBand_IdAndStatusOrderByPerformanceDateAsc(Long bandId, PerformanceStatus status);

    // 후보 밴드 중 최근 30일 내 공연 이력이 있는 밴드 id만 추려서 N+1 조회를 피함
    @Query("SELECT DISTINCT p.band.id FROM Performance p " +
            "WHERE p.band.id IN :bandIds AND p.status = :status AND p.performanceDate >= :since")
    @IncludesPendingBands(reason = "공연은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    List<Long> findBandIdsWithRecentPerformance(
            @Param("bandIds") List<Long> bandIds,
            @Param("status") PerformanceStatus status,
            @Param("since") LocalDate since
    );

    Long countByBand_IdAndStatus(Long bandId, PerformanceStatus status);

    // BandAdapter에서 사용 : 현재까지 내가 속한 밴드가 진행한 공연의 수를 조회
    Long countByBand_IdAndStatusAndPerformanceDateBefore(Long band_id, PerformanceStatus status, LocalDate now);

    // FanHomeAdapter에서 사용 : 팔로우한 밴드들의 아직 시작하지 않은 ACTIVE 공연을 시작 일시가 가까운 순으로 조회
    @Query("SELECT p FROM Performance p " +
            "WHERE p.band.id IN :bandIds AND p.status = :status " +
            "AND (p.performanceDate > :today " +
            "     OR (p.performanceDate = :today AND (p.startTime IS NULL OR p.startTime >= :now))) " +
            "ORDER BY p.performanceDate ASC, p.startTime ASC")
    @IncludesPendingBands(reason = "공연은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    List<Performance> findUpcomingByBandIds(
            @Param("bandIds") List<Long> bandIds,
            @Param("status") PerformanceStatus status,
            @Param("today") LocalDate today,
            @Param("now") LocalTime now,
            Pageable pageable
    );

    // FanHomeAdapter에서 사용 : 아직 시작하지 않은 ACTIVE 공연을 관심 등록 수가 많은 순으로 조회 (추천 공연, 검수 통과 밴드만)
    @Query("SELECT p FROM Performance p " +
            "LEFT JOIN PerformanceInterest pi ON pi.performance = p " +
            "WHERE p.status = :status " +
            "AND p.band.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED " +
            "AND (p.performanceDate > :today " +
            "     OR (p.performanceDate = :today AND (p.startTime IS NULL OR p.startTime >= :now))) " +
            "GROUP BY p " +
            "ORDER BY COUNT(pi) DESC, p.id DESC")
    List<Performance> findPopularByInterest(
            @Param("status") PerformanceStatus status,
            @Param("today") LocalDate today,
            @Param("now") LocalTime now,
            Pageable pageable
    );

    // 다가오는 공연 목록(임박순) : 팔로우 밴드의 아직 시작 안 한 ACTIVE 공연을 날짜·시각 가까운 순으로
    @Query("SELECT p FROM Performance p " +
            "WHERE p.band.id IN :bandIds AND p.status = :status " +
            "AND (p.performanceDate > :today " +
            "     OR (p.performanceDate = :today AND (p.startTime IS NULL OR p.startTime >= :now))) " +
            "ORDER BY p.performanceDate ASC, p.startTime ASC, p.id ASC")
    @IncludesPendingBands(reason = "공연은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    Slice<Performance> findUpcomingImminent(
            @Param("bandIds") List<Long> bandIds,
            @Param("status") PerformanceStatus status,
            @Param("today") LocalDate today,
            @Param("now") LocalTime now,
            Pageable pageable
    );

    // 다가오는 공연 목록(최신순) : 최근 등록된 순
    @Query("SELECT p FROM Performance p " +
            "WHERE p.band.id IN :bandIds AND p.status = :status " +
            "AND (p.performanceDate > :today " +
            "     OR (p.performanceDate = :today AND (p.startTime IS NULL OR p.startTime >= :now))) " +
            "ORDER BY p.createdAt DESC, p.id DESC")
    @IncludesPendingBands(reason = "공연은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    Slice<Performance> findUpcomingLatest(
            @Param("bandIds") List<Long> bandIds,
            @Param("status") PerformanceStatus status,
            @Param("today") LocalDate today,
            @Param("now") LocalTime now,
            Pageable pageable
    );

    // 다가오는 공연 목록(인기순) : 관심 등록 수 많은 순
    @Query("SELECT p FROM Performance p " +
            "LEFT JOIN PerformanceInterest pi ON pi.performance = p " +
            "WHERE p.band.id IN :bandIds AND p.status = :status " +
            "AND (p.performanceDate > :today " +
            "     OR (p.performanceDate = :today AND (p.startTime IS NULL OR p.startTime >= :now))) " +
            "GROUP BY p " +
            "ORDER BY COUNT(pi) DESC, p.id DESC")
    @IncludesPendingBands(reason = "공연은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    Slice<Performance> findUpcomingPopular(
            @Param("bandIds") List<Long> bandIds,
            @Param("status") PerformanceStatus status,
            @Param("today") LocalDate today,
            @Param("now") LocalTime now,
            Pageable pageable
    );

    // 추천 공연 목록(인기순) : 팔로우 무관 전체 공연 대상, 아직 시작 안 한 ACTIVE 공연을 관심 등록 수 많은 순으로 (검수 통과 밴드만)
    @Query("SELECT p FROM Performance p " +
            "LEFT JOIN PerformanceInterest pi ON pi.performance = p " +
            "WHERE p.status = :status " +
            "AND p.band.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED " +
            "AND (p.performanceDate > :today " +
            "     OR (p.performanceDate = :today AND (p.startTime IS NULL OR p.startTime >= :now))) " +
            "GROUP BY p " +
            "ORDER BY COUNT(pi) DESC, p.id DESC")
    Slice<Performance> findRecommendedPopular(
            @Param("status") PerformanceStatus status,
            @Param("today") LocalDate today,
            @Param("now") LocalTime now,
            Pageable pageable
    );

    // 추천 공연 목록(임박순) : 팔로우 무관 전체 공연 대상, 아직 시작 안 한 ACTIVE 공연을 날짜·시각 가까운 순으로 (검수 통과 밴드만)
    @Query("SELECT p FROM Performance p " +
            "WHERE p.status = :status " +
            "AND p.band.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED " +
            "AND (p.performanceDate > :today " +
            "     OR (p.performanceDate = :today AND (p.startTime IS NULL OR p.startTime >= :now))) " +
            "ORDER BY p.performanceDate ASC, p.startTime ASC, p.id ASC")
    Slice<Performance> findRecommendedImminent(
            @Param("status") PerformanceStatus status,
            @Param("today") LocalDate today,
            @Param("now") LocalTime now,
            Pageable pageable
    );

    // 공연 달력 : 팔로우 밴드의 해당 월(기간) ACTIVE 공연이 있는 날짜(distinct, 지난 공연 포함)
    @Query("SELECT DISTINCT p.performanceDate FROM Performance p " +
            "WHERE p.band.id IN :bandIds AND p.status = :status " +
            "AND p.performanceDate BETWEEN :startDate AND :endDate " +
            "ORDER BY p.performanceDate ASC")
    @IncludesPendingBands(reason = "공연은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    List<LocalDate> findPerformanceDatesByBandIds(
            @Param("bandIds") List<Long> bandIds,
            @Param("status") PerformanceStatus status,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );

    // 특정 날짜 공연 목록 : 시간 빠른 순, 시간이 같으면 제목 가나다순
    @Query("SELECT p FROM Performance p " +
            "WHERE p.band.id IN :bandIds AND p.status = :status AND p.performanceDate = :date " +
            "ORDER BY p.startTime ASC, p.title ASC, p.id ASC")
    @IncludesPendingBands(reason = "공연은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    Slice<Performance> findPerformancesByDate(
            @Param("bandIds") List<Long> bandIds,
            @Param("status") PerformanceStatus status,
            @Param("date") LocalDate date,
            Pageable pageable
    );

    // SearchAdapter에서 사용 : 검색 전체 재색인 청크 조회 (id keyset 페이징, 스칼라 + 밴드 id·이름만 DTO projection, 검수 통과 밴드만)
    @Query("SELECT new com.umc.bscene.domain.search.dto.index.PerformanceIndexSource(" +
            "p.id, p.title, p.description, p.genre, p.region, p.performanceDate, p.startTime, " +
            "p.venue, p.posterImageUrl, b.id, b.name) " +
            "FROM Performance p JOIN p.band b " +
            "WHERE p.status = :status " +
            "AND b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED " +
            "AND p.id > :lastId " +
            "ORDER BY p.id ASC")
    List<PerformanceIndexSource> findIndexChunkByStatus(
            @Param("status") PerformanceStatus status,
            @Param("lastId") Long lastId,
            Pageable pageable
    );

    // SearchAdapter에서 사용 : 검색 단건 색인용 (band fetch join, 검수 통과 밴드만)
    @Query("SELECT p FROM Performance p JOIN FETCH p.band b WHERE p.id = :id AND p.status = :status " +
            "AND b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED")
    Optional<Performance> findByIdAndStatusWithBand(@Param("id") Long id, @Param("status") PerformanceStatus status);

    // SearchAdapter에서 사용 : 밴드 정보 변경 시 연쇄 재색인용 (band fetch join, 검수 통과 밴드만)
    @Query("SELECT p FROM Performance p JOIN FETCH p.band b WHERE b.id = :bandId AND p.status = :status " +
            "AND b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED")
    List<Performance> findAllByBandIdAndStatusWithBand(@Param("bandId") Long bandId, @Param("status") PerformanceStatus status);
}
