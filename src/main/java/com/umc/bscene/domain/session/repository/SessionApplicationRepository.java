package com.umc.bscene.domain.session.repository;

import com.umc.bscene.domain.session.entity.SessionApplication;
import com.umc.bscene.domain.session.enums.Part;
import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.session.enums.SkillLevel;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Modifying;

import java.util.List;
import java.util.Optional;
import java.time.LocalDateTime;

public interface SessionApplicationRepository extends JpaRepository<SessionApplication, Long> {

    long countByUserIdAndDeletedAtIsNull(Long userId);

    boolean existsByUserIdAndPurposeAndDeletedAtIsNull(Long userId, String purpose);

    boolean existsByUserIdAndPurposeAndDeletedAtIsNullAndSessionApplicationIdNot(
            Long userId,
            String purpose,
            Long sessionApplicationId
    );

    List<SessionApplication> findAllByUserIdAndDeletedAtIsNullOrderBySessionApplicationIdAsc(
            Long userId
    );

    Optional<SessionApplication> findBySessionApplicationIdAndUserIdAndDeletedAtIsNull(
            Long sessionApplicationId,
            Long userId
    );

    @Query("""
        SELECT DISTINCT sa
        FROM SessionApplication sa
        LEFT JOIN FETCH sa.portfolioLinks
        WHERE sa.userId = :userId
          AND sa.deletedAt IS NULL
        ORDER BY sa.sessionApplicationId ASC
    """)
    List<SessionApplication> findAllByUserIdWithPortfolioLinks(@Param("userId") Long userId);

    @Query("""
        SELECT DISTINCT sa
        FROM SessionApplication sa
        LEFT JOIN FETCH sa.portfolioLinks
        WHERE sa.sessionApplicationId = :sessionApplicationId
          AND sa.userId = :userId
          AND sa.deletedAt IS NULL
    """)
    Optional<SessionApplication> findByIdAndUserIdWithPortfolioLinks(
            @Param("sessionApplicationId") Long sessionApplicationId,
            @Param("userId") Long userId
    );

    @Query("""
        SELECT DISTINCT sa
        FROM SessionApplication sa
        LEFT JOIN FETCH sa.portfolioLinks
        WHERE sa.sessionApplicationId = :sessionApplicationId
          AND sa.purpose = :purpose
          AND sa.isPublic = true
          AND sa.deletedAt IS NULL
    """)
    Optional<SessionApplication> findPublicDetailWithPortfolioLinks(
            @Param("sessionApplicationId") Long sessionApplicationId,
            @Param("purpose") String purpose
    );

    @Query("""
        SELECT sa
        FROM SessionApplication sa
        LEFT JOIN User u ON u.id = sa.userId
        WHERE sa.deletedAt IS NULL
          AND sa.purpose = :purpose
          AND sa.isPublic = true
          AND sa.userId <> :viewerUserId
          AND (:region IS NULL OR sa.region = :region)
          AND (:skillLevel IS NULL OR sa.skillLevel = :skillLevel)
          AND (:part IS NULL OR sa.part = :part)
          AND (:genre IS NULL OR sa.genre = :genre)
          AND (:keyword IS NULL
               OR LOWER(COALESCE(u.name, sa.nickname)) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(sa.title) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR LOWER(sa.oneLineIntro) LIKE LOWER(CONCAT('%', :keyword, '%')))
          AND (:cursorId IS NULL OR sa.sessionApplicationId < :cursorId)
        ORDER BY sa.sessionApplicationId DESC
    """)
    List<SessionApplication> searchDefaultApplications(
            @Param("viewerUserId") Long viewerUserId,
            @Param("purpose") String purpose,
            @Param("region") Region region,
            @Param("skillLevel") SkillLevel skillLevel,
            @Param("part") Part part,
            @Param("genre") Genre genre,
            @Param("keyword") String keyword,
            @Param("cursorId") Long cursorId,
            Pageable pageable
    );

    String APPLICATION_MATCH_COUNT = """
        ((CASE WHEN sa.region = :preferredRegion THEN 1 ELSE 0 END)
         + (CASE WHEN sa.genre = :preferredGenre THEN 1 ELSE 0 END))
        """;

    String CURSOR_MATCH_COUNT = """
        ((CASE WHEN cursorApplication.region = :preferredRegion THEN 1 ELSE 0 END)
         + (CASE WHEN cursorApplication.genre = :preferredGenre THEN 1 ELSE 0 END))
        """;

    @Query("""
        SELECT sa
        FROM SessionApplication sa
        LEFT JOIN SessionApplication cursorApplication ON cursorApplication.sessionApplicationId = :cursorId
          AND cursorApplication.purpose = :purpose
          AND cursorApplication.isPublic = true
          AND cursorApplication.userId <> :viewerUserId
        WHERE sa.deletedAt IS NULL
          AND sa.purpose = :purpose
          AND sa.isPublic = true
          AND sa.userId <> :viewerUserId
          AND (:cursorId IS NULL OR
        """ + APPLICATION_MATCH_COUNT + " < " + CURSOR_MATCH_COUNT + " OR (" +
        APPLICATION_MATCH_COUNT + " = " + CURSOR_MATCH_COUNT + """
          AND sa.sessionApplicationId < :cursorId))
        ORDER BY
        """ + APPLICATION_MATCH_COUNT + " DESC, sa.sessionApplicationId DESC")
    List<SessionApplication> searchByPreferredRegionAndGenre(
            @Param("viewerUserId") Long viewerUserId,
            @Param("purpose") String purpose,
            @Param("preferredRegion") Region preferredRegion,
            @Param("preferredGenre") Genre preferredGenre,
            @Param("cursorId") Long cursorId,
            Pageable pageable
    );

    Optional<SessionApplication>
    findFirstByUserIdAndPurposeAndDeletedAtIsNullOrderBySessionApplicationIdDesc(
            Long userId,
            String purpose
    );

    // 회원 탈퇴 정리: 지원서를 비공개 soft delete하고 실명 스냅샷(nickname)을 익명화한다
    // (제출 이력·대화방이 지원서를 FK로 참조하므로 행은 남긴다)
    @Modifying
    @Query("""
            UPDATE SessionApplication a
            SET a.deletedAt = COALESCE(a.deletedAt, :now),
                a.isPublic = false,
                a.nickname = :anonymizedNickname
            WHERE a.userId = :userId
            """)
    int withdrawAllByUserId(
            @Param("userId") Long userId,
            @Param("anonymizedNickname") String anonymizedNickname,
            @Param("now") LocalDateTime now
    );
}
