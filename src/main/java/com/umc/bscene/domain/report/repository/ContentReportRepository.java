package com.umc.bscene.domain.report.repository;

import com.umc.bscene.domain.report.entity.ContentReport;
import com.umc.bscene.domain.report.enums.ReportTargetType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

public interface ContentReportRepository extends JpaRepository<ContentReport, Long> {

    // 같은 신고자가 같은 대상을 이미 신고했는지 (중복 신고 방어)
    boolean existsByReporterIdAndTargetTypeAndTargetId(Long reporterId, ReportTargetType targetType, Long targetId);

    // 디스코드 알림 미발송 건 스캔
    List<ContentReport> findTop20ByDiscordNotifiedAtIsNullAndCreatedAtBetweenOrderByCreatedAtAsc(
            LocalDateTime start,
            LocalDateTime end
    );

    // 벌크 UPDATE로 영속성 컨텍스트 없이도 마킹 가능
    @Transactional
    @Modifying
    @Query("update ContentReport r set r.discordNotifiedAt = :notifiedAt where r.id = :id")
    void markDiscordNotified(@Param("id") Long id, @Param("notifiedAt") LocalDateTime notifiedAt);
}
