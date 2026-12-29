package com.umc.bscene.domain.session.repository;

import com.umc.bscene.domain.band.annotation.IncludesPendingBands;
import com.umc.bscene.domain.session.entity.SessionRecruitment;
import com.umc.bscene.domain.session.enums.Part;
import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.session.enums.SkillLevel;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Modifying;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SessionRecruitmentRepository extends JpaRepository<SessionRecruitment, Long> {

    // Serialize submissions to the same recruitment before checking applicant-level duplicates.
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM SessionRecruitment r WHERE r.sessionRecruitmentId = :id AND r.deletedAt IS NULL")
    Optional<SessionRecruitment> findForSubmission(@Param("id") Long id);

    // 기존: 단건 조회/수정/삭제용
    Optional<SessionRecruitment> findBySessionRecruitmentIdAndDeletedAtIsNull(Long sessionRecruitmentId);

    @Query("""
        SELECT sr
        FROM SessionRecruitment sr
        JOIN FETCH sr.band
        WHERE sr.band.id = :bandId
          AND sr.deletedAt IS NULL
          AND (:cursorId IS NULL OR sr.sessionRecruitmentId < :cursorId)
        ORDER BY sr.sessionRecruitmentId DESC
    """)
    @IncludesPendingBands(reason = "세션 모집은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    List<SessionRecruitment> findManagedRecruitments(
            @Param("bandId") Long bandId,
            @Param("cursorId") Long cursorId,
            Pageable pageable
    );

    @Query("""
        SELECT sr
        FROM SessionRecruitment sr
        JOIN FETCH sr.band b
        WHERE sr.deletedAt IS NULL
          AND b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED
          AND sr.deadlineAt > :now
          AND (:part IS NULL OR sr.part = :part)
          AND (:skillLevel IS NULL OR sr.skillLevel = :skillLevel)
          AND (:genre IS NULL OR sr.genre = :genre)
          AND (:region IS NULL OR sr.region = :region)
          AND (:keyword IS NULL OR LOWER(sr.recruitmentTitle)
              LIKE LOWER(CONCAT('%', :keyword, '%')))
          AND (:cursorId IS NULL OR sr.sessionRecruitmentId < :cursorId)
        ORDER BY sr.sessionRecruitmentId DESC
    """)
    List<SessionRecruitment> findLatestRecruitments(
            @Param("now") LocalDateTime now,
            @Param("part") Part part,
            @Param("skillLevel") SkillLevel skillLevel,
            @Param("genre") Genre genre,
            @Param("region") Region region,
            @Param("keyword") String keyword,
            @Param("cursorId") Long cursorId,
            Pageable pageable
    );

    @Query("""
        SELECT sr
        FROM SessionRecruitment sr
        JOIN FETCH sr.band b
        WHERE sr.deletedAt IS NULL
          AND b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED
          AND sr.deadlineAt > :now
          AND (:part IS NULL OR sr.part = :part)
          AND (:skillLevel IS NULL OR sr.skillLevel = :skillLevel)
          AND (:genre IS NULL OR sr.genre = :genre)
          AND (:region IS NULL OR sr.region = :region)
          AND (:keyword IS NULL OR LOWER(sr.recruitmentTitle)
              LIKE LOWER(CONCAT('%', :keyword, '%')))
          AND (:cursorId IS NULL
              OR sr.deadlineAt > (
                  SELECT cursor.deadlineAt
                  FROM SessionRecruitment cursor
                  WHERE cursor.sessionRecruitmentId = :cursorId
              )
              OR (sr.deadlineAt = (
                  SELECT cursor.deadlineAt
                  FROM SessionRecruitment cursor
                  WHERE cursor.sessionRecruitmentId = :cursorId
              ) AND sr.sessionRecruitmentId < :cursorId))
        ORDER BY sr.deadlineAt ASC, sr.sessionRecruitmentId DESC
    """)
    List<SessionRecruitment> findImminentRecruitments(
            @Param("now") LocalDateTime now,
            @Param("part") Part part,
            @Param("skillLevel") SkillLevel skillLevel,
            @Param("genre") Genre genre,
            @Param("region") Region region,
            @Param("keyword") String keyword,
            @Param("cursorId") Long cursorId,
            Pageable pageable
    );

    // 내 밴드가 받은 공고 커서 페이지 : 진행 중(OPEN), 마감 임박순
    // 유효한 지원이 하나도 없는 공고는 제외 (취소된 지원만 있는 공고 포함)
    @Query("""
        SELECT sr.sessionRecruitmentId
        FROM SessionRecruitment sr
        WHERE sr.band.id = :bandId
          AND sr.deletedAt IS NULL
          AND sr.deadlineAt > :now
          AND EXISTS (
              SELECT 1
              FROM SessionApplicationSubmission sas
              WHERE sas.sessionRecruitment = sr
                AND sas.status <> com.umc.bscene.domain.session.enums.ApplicationStatus.CANCELED
          )
          AND (:cursorId IS NULL
              OR sr.deadlineAt > (
                  SELECT cursor.deadlineAt
                  FROM SessionRecruitment cursor
                  WHERE cursor.sessionRecruitmentId = :cursorId
              )
              OR (sr.deadlineAt = (
                  SELECT cursor.deadlineAt
                  FROM SessionRecruitment cursor
                  WHERE cursor.sessionRecruitmentId = :cursorId
              ) AND sr.sessionRecruitmentId < :cursorId))
        ORDER BY sr.deadlineAt ASC, sr.sessionRecruitmentId DESC
    """)
    @IncludesPendingBands(reason = "세션 모집은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    List<Long> findOpenRecruitmentIdsByBandId(
            @Param("bandId") Long bandId,
            @Param("now") LocalDateTime now,
            @Param("cursorId") Long cursorId,
            Pageable pageable
    );

    // 내 밴드가 받은 공고 커서 페이지 : 마감(CLOSE), 최근에 마감된 순
    @Query("""
        SELECT sr.sessionRecruitmentId
        FROM SessionRecruitment sr
        WHERE sr.band.id = :bandId
          AND sr.deletedAt IS NULL
          AND sr.deadlineAt <= :now
          AND sr.deadlineAt > :visibleSince
          AND EXISTS (
              SELECT 1
              FROM SessionApplicationSubmission sas
              WHERE sas.sessionRecruitment = sr
                AND sas.status <> com.umc.bscene.domain.session.enums.ApplicationStatus.CANCELED
          )
          AND (:cursorId IS NULL
              OR sr.deadlineAt < (
                  SELECT cursor.deadlineAt
                  FROM SessionRecruitment cursor
                  WHERE cursor.sessionRecruitmentId = :cursorId
              )
              OR (sr.deadlineAt = (
                  SELECT cursor.deadlineAt
                  FROM SessionRecruitment cursor
                  WHERE cursor.sessionRecruitmentId = :cursorId
              ) AND sr.sessionRecruitmentId < :cursorId))
        ORDER BY sr.deadlineAt DESC, sr.sessionRecruitmentId DESC
    """)
    @IncludesPendingBands(reason = "세션 모집은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    List<Long> findClosedRecruitmentIdsByBandId(
            @Param("bandId") Long bandId,
            @Param("now") LocalDateTime now,
            @Param("visibleSince") LocalDateTime visibleSince,
            @Param("cursorId") Long cursorId,
            Pageable pageable
    );

    // 현재부터 24시간 이내에 마감되며 아직 알림을 발송하지 않은 공고 조회
    @Query("""
        SELECT sr
        FROM SessionRecruitment sr
        JOIN FETCH sr.band
        WHERE sr.deletedAt IS NULL
          AND sr.deadlineReminderSentAt IS NULL
          AND sr.deadlineAt > :now
          AND sr.deadlineAt <= :reminderLimit
        ORDER BY sr.deadlineAt ASC, sr.sessionRecruitmentId ASC
    """)
    @IncludesPendingBands(reason = "세션 모집은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    List<SessionRecruitment> findDeadlineReminderTargets(
            @Param("now") LocalDateTime now,
            @Param("reminderLimit") LocalDateTime reminderLimit
    );

    // 승계할 정식 멤버 없이 오너가 탈퇴한 밴드의 진행 중 공고 내리기 (soft delete)
    @Modifying
    @Query("""
            UPDATE SessionRecruitment r
            SET r.deletedAt = :now
            WHERE r.band.id = :bandId
              AND r.deletedAt IS NULL
            """)
    @IncludesPendingBands(reason = "id 스코프 정리 연산 - 공개 조회가 아니며 대상 밴드의 검수 상태와 무관하다")
    int softDeleteAllByBandId(@Param("bandId") Long bandId, @Param("now") LocalDateTime now);
}
