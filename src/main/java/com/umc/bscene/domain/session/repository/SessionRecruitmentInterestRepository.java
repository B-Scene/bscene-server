package com.umc.bscene.domain.session.repository;

import com.umc.bscene.domain.band.annotation.IncludesPendingBands;
import com.umc.bscene.domain.session.entity.SessionRecruitmentInterest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Set;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;

public interface SessionRecruitmentInterestRepository
        extends JpaRepository<SessionRecruitmentInterest, Long> {

    boolean existsBySessionRecruitment_SessionRecruitmentIdAndUser_Id(
            Long sessionRecruitmentId,
            Long userId
    );

    void deleteBySessionRecruitment_SessionRecruitmentIdAndUser_Id(
            Long sessionRecruitmentId,
            Long userId
    );

    @Query("""
            SELECT interest.sessionRecruitment.sessionRecruitmentId
            FROM SessionRecruitmentInterest interest
            WHERE interest.user.id = :userId
              AND interest.sessionRecruitment.sessionRecruitmentId IN :recruitmentIds
            """)
    Set<Long> findInterestedRecruitmentIds(
            @Param("userId") Long userId,
            @Param("recruitmentIds") Collection<Long> recruitmentIds
    );

    @Query("""
        SELECT interest
        FROM SessionRecruitmentInterest interest
        JOIN FETCH interest.sessionRecruitment recruitment
        JOIN FETCH recruitment.band
        WHERE interest.user.id = :userId
          AND recruitment.deletedAt IS NULL
          AND (:cursorId IS NULL OR interest.sessionRecruitmentInterestId < :cursorId)
        ORDER BY interest.sessionRecruitmentInterestId DESC
    """)
    @IncludesPendingBands(reason = "세션 모집은 활동 생성 게이트(BAND_NOT_VERIFIED)로 ACCEPTED 밴드에서만 생성된다")
    List<SessionRecruitmentInterest> findMyInterests(
            @Param("userId") Long userId,
            @Param("cursorId") Long cursorId,
            Pageable pageable
    );

    // 회원 탈퇴 정리: 영속성 컨텍스트를 비우지 않는 벌크 연산 (탈퇴 트랜잭션의 다른 변경을 보존)
    @Modifying
    @Query("DELETE FROM SessionRecruitmentInterest i WHERE i.user.id = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}
