package com.umc.bscene.domain.performance.repository;

import com.umc.bscene.domain.performance.dto.PerformanceInterestCount;
import com.umc.bscene.domain.performance.entity.PerformanceInterest;
import com.umc.bscene.domain.performance.enums.PerformanceStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Modifying;

import java.time.LocalDate;
import java.util.List;

public interface PerformanceInterestRepository extends JpaRepository<PerformanceInterest, Long> {

    // 사용자와 공연 사이에 관심 등록이 존재하는지 확인
    boolean existsByPerformance_IdAndUser_Id(Long performanceId, Long userId);

    // 공연에 대한 관심 등록 수 집계
    long countByPerformance_Id(Long performanceId);

    // 사용자가 관심 등록한 공연 수 집계 (삭제된 공연 제외)
    @Query("SELECT COUNT(pi) FROM PerformanceInterest pi " +
            "WHERE pi.user.id = :userId AND pi.performance.status = :status")
    long countInterestedByUserId(
            @Param("userId") Long userId,
            @Param("status") PerformanceStatus status
    );

    // 공연 목록에서 사용자가 관심 등록한 공연 id만 일괄 조회 (관심 여부 표시용)
    @Query("SELECT pi.performance.id FROM PerformanceInterest pi " +
            "WHERE pi.user.id = :userId AND pi.performance.id IN :performanceIds")
    List<Long> findInterestedPerformanceIds(
            @Param("userId") Long userId,
            @Param("performanceIds") List<Long> performanceIds
    );

    // 관심 공연 총 개수 : 연도 필터가 적용된 관심 공연 수 (목록 상단 "관심 공연 N개"용, 삭제된 공연 제외)
    @Query("SELECT COUNT(pi) FROM PerformanceInterest pi " +
            "JOIN pi.performance p " +
            "WHERE pi.user.id = :userId " +
            "AND p.status = :performanceStatus " +
            "AND (:startDate IS NULL OR p.performanceDate >= :startDate) " +
            "AND (:endDate IS NULL OR p.performanceDate <= :endDate)")
    long countInterestList(
            @Param("userId") Long userId,
            @Param("performanceStatus") PerformanceStatus performanceStatus,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );

    // 관심 공연 목록 : 날짜/시간 빠른 순(같으면 제목순)으로 조회 (삭제된 공연 제외, 연도 필터)
    @Query("SELECT pi FROM PerformanceInterest pi " +
            "JOIN FETCH pi.performance p " +
            "WHERE pi.user.id = :userId " +
            "AND p.status = :performanceStatus " +
            "AND (:startDate IS NULL OR p.performanceDate >= :startDate) " +
            "AND (:endDate IS NULL OR p.performanceDate <= :endDate) " +
            "ORDER BY p.performanceDate ASC, p.startTime ASC, p.title ASC, p.id ASC")
    Slice<PerformanceInterest> findInterestList(
            @Param("userId") Long userId,
            @Param("performanceStatus") PerformanceStatus performanceStatus,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            Pageable pageable
    );

    // 사용자와 공연 사이의 관심 등록을 삭제
    void deleteByPerformance_IdAndUser_Id(Long performanceId, Long userId);

    // SearchAdapter에서 사용 : 공연별 관심 등록 수 일괄 집계 (검색 인기순 popularity 색인용)
    @Query("SELECT new com.umc.bscene.domain.performance.dto.PerformanceInterestCount(pi.performance.id, COUNT(pi)) " +
            "FROM PerformanceInterest pi GROUP BY pi.performance.id")
    List<PerformanceInterestCount> countGroupedByPerformance();

    // SearchAdapter에서 사용 : 지정한 공연들의 관심 등록 수 일괄 집계 (밴드 연쇄 재색인용)
    @Query("SELECT new com.umc.bscene.domain.performance.dto.PerformanceInterestCount(pi.performance.id, COUNT(pi)) " +
            "FROM PerformanceInterest pi " +
            "WHERE pi.performance.id IN :performanceIds GROUP BY pi.performance.id")
    List<PerformanceInterestCount> countGroupedByPerformanceIds(@Param("performanceIds") List<Long> performanceIds);

    // 회원 탈퇴 정리: 영속성 컨텍스트를 비우지 않는 벌크 연산 (탈퇴 트랜잭션의 다른 변경을 보존)
    @Modifying
    @Query("DELETE FROM PerformanceInterest pi WHERE pi.user.id = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}
