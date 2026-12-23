package com.umc.bscene.domain.report.scheduler;

import com.umc.bscene.domain.report.entity.ContentReport;
import com.umc.bscene.domain.report.enums.ReportTargetType;
import com.umc.bscene.domain.report.repository.ContentReportRepository;
import com.umc.bscene.domain.report.service.ContentReportDiscordSender;
import com.umc.bscene.domain.stream.enums.ReportType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 게시물·댓글 신고 디스코드 알림 재발송 스케줄러 검증.
 * - [현재 - 7일, 현재 - 5분] 구간의 미발송 건만 스캔한다
 * - 한 건이라도 실패하면 이번 주기를 중단하고 예외를 밖으로 내보내지 않는다
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ContentReportNotifyRetryScheduler")
class ContentReportNotifyRetrySchedulerTest {

    private static final Duration IMMEDIATE_SEND_GRACE = Duration.ofMinutes(5);
    private static final Duration RESEND_EXPIRE = Duration.ofDays(7);

    @Mock private ContentReportRepository contentReportRepository;
    @Mock private ContentReportDiscordSender contentReportDiscordSender;

    private ContentReportNotifyRetryScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new ContentReportNotifyRetryScheduler(contentReportRepository, contentReportDiscordSender);
    }

    private ContentReport report(Long targetId) {
        return ContentReport.builder()
                .targetType(ReportTargetType.POST)
                .targetId(targetId)
                .reporterId(1L)
                .reportType(ReportType.SPAM)
                .build();
    }

    private void stubTargets(List<ContentReport> targets) {
        when(contentReportRepository.findTop20ByDiscordNotifiedAtIsNullAndCreatedAtBetweenOrderByCreatedAtAsc(any(), any()))
                .thenReturn(targets);
    }

    @Test
    @DisplayName("[현재 - 7일, 현재 - 5분] 구간의 미발송 건을 조회한다")
    void queriesSevenDayWindowExcludingLastFiveMinutes() {
        stubTargets(List.of());
        LocalDateTime before = LocalDateTime.now();

        scheduler.resendUnnotifiedReports();

        LocalDateTime after = LocalDateTime.now();
        ArgumentCaptor<LocalDateTime> start = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> end = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(contentReportRepository)
                .findTop20ByDiscordNotifiedAtIsNullAndCreatedAtBetweenOrderByCreatedAtAsc(start.capture(), end.capture());
        assertThat(end.getValue()).isBetween(before.minus(IMMEDIATE_SEND_GRACE), after.minus(IMMEDIATE_SEND_GRACE));
        assertThat(start.getValue()).isBetween(before.minus(RESEND_EXPIRE), after.minus(RESEND_EXPIRE));
        verifyNoInteractions(contentReportDiscordSender);
    }

    @Test
    @DisplayName("조회된 순서대로 모든 미발송 건을 발송한다")
    void sendsEveryTargetInOrder() {
        ContentReport first = report(10L);
        ContentReport second = report(11L);
        stubTargets(List.of(first, second));

        scheduler.resendUnnotifiedReports();

        InOrder inOrder = inOrder(contentReportDiscordSender);
        inOrder.verify(contentReportDiscordSender).sendReportNotification(first);
        inOrder.verify(contentReportDiscordSender).sendReportNotification(second);
        inOrder.verifyNoMoreInteractions();
    }

    @Test
    @DisplayName("한 건이 실패하면 남은 건을 시도하지 않고, 예외를 밖으로 내보내지 않는다")
    void stopsOnFirstFailureWithoutThrowing() {
        ContentReport first = report(10L);
        ContentReport second = report(11L);
        stubTargets(List.of(first, second));
        doThrow(new IllegalStateException("디스코드 장애")).when(contentReportDiscordSender).sendReportNotification(first);

        assertThatCode(() -> scheduler.resendUnnotifiedReports()).doesNotThrowAnyException();

        verify(contentReportDiscordSender, never()).sendReportNotification(second);
    }
}
