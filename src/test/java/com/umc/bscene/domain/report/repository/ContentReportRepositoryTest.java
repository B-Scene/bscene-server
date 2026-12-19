package com.umc.bscene.domain.report.repository;

import com.umc.bscene.domain.report.entity.ContentReport;
import com.umc.bscene.domain.report.enums.ReportTargetType;
import com.umc.bscene.domain.stream.enums.ReportType;
import com.umc.bscene.global.config.JpaAuditingConfig;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
@DisplayName("ContentReportRepository")
class ContentReportRepositoryTest {

    @Autowired private ContentReportRepository contentReportRepository;
    @Autowired private EntityManager entityManager;

    private ContentReport report(Long reporterId, ReportTargetType targetType, Long targetId) {
        return ContentReport.builder()
                .targetType(targetType)
                .targetId(targetId)
                .reporterId(reporterId)
                .reportType(ReportType.PRIVACY)
                .build();
    }

    @Test
    @DisplayName("같은 신고자가 같은 대상을 다시 저장하면 unique 제약에 걸린다")
    void rejectsDuplicateReport() {
        contentReportRepository.saveAndFlush(report(1L, ReportTargetType.POST, 10L));

        assertThatThrownBy(() -> contentReportRepository.saveAndFlush(report(1L, ReportTargetType.POST, 10L)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("대상 종류·대상·신고자 중 하나라도 다르면 저장되고, exists 조회는 정확한 조합만 찾는다")
    void allowsDifferentCombination() {
        contentReportRepository.saveAndFlush(report(1L, ReportTargetType.POST, 10L));
        contentReportRepository.saveAndFlush(report(1L, ReportTargetType.COMMENT, 10L));
        contentReportRepository.saveAndFlush(report(2L, ReportTargetType.POST, 10L));

        assertThat(contentReportRepository.existsByReporterIdAndTargetTypeAndTargetId(1L, ReportTargetType.POST, 10L)).isTrue();
        assertThat(contentReportRepository.existsByReporterIdAndTargetTypeAndTargetId(1L, ReportTargetType.POST, 11L)).isFalse();
    }

    @Test
    @DisplayName("미발송 건만 재발송 스캔에 잡히고, 마킹하면 빠진다")
    void scansOnlyUnnotifiedReports() {
        ContentReport saved = contentReportRepository.saveAndFlush(report(1L, ReportTargetType.POST, 10L));
        LocalDateTime start = LocalDateTime.now().minusDays(1);
        LocalDateTime end = LocalDateTime.now().plusDays(1);

        assertThat(contentReportRepository
                .findTop20ByDiscordNotifiedAtIsNullAndCreatedAtBetweenOrderByCreatedAtAsc(start, end))
                .extracting(ContentReport::getId).containsExactly(saved.getId());

        contentReportRepository.markDiscordNotified(saved.getId(), LocalDateTime.now());
        entityManager.clear();

        assertThat(contentReportRepository
                .findTop20ByDiscordNotifiedAtIsNullAndCreatedAtBetweenOrderByCreatedAtAsc(start, end)).isEmpty();
    }
}
