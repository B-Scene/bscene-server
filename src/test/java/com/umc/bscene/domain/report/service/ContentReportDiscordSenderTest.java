package com.umc.bscene.domain.report.service;

import com.umc.bscene.domain.report.dto.request.ReportDiscordWebhookRequest;
import com.umc.bscene.domain.report.entity.ContentReport;
import com.umc.bscene.domain.report.enums.ReportTargetType;
import com.umc.bscene.domain.report.port.ReportDiscordWebhookPort;
import com.umc.bscene.domain.report.repository.ContentReportRepository;
import com.umc.bscene.domain.stream.enums.ReportType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 게시물·댓글 신고 디스코드 알림 발송 검증.
 * - 대상 종류별 템플릿에 신고 정보를 채운다
 * - 웹훅 발송이 성공한 뒤에야 발송 완료로 마킹한다
 * - 즉시 발송(@Async) 경로는 예외를 삼킨다
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ContentReportDiscordSender")
class ContentReportDiscordSenderTest {

    @Mock private ReportDiscordWebhookPort discordWebhookPort;
    @Mock private ContentReportRepository contentReportRepository;

    private ContentReportDiscordSender sender;

    @BeforeEach
    void setUp() {
        sender = new ContentReportDiscordSender(discordWebhookPort, contentReportRepository);
    }

    // id는 DB가 채우는 값이라 빌더에 없으므로 테스트에서만 주입한다
    private static ContentReport withId(Long id, ContentReport report) {
        ReflectionTestUtils.setField(report, "id", id);
        return report;
    }

    private String sentContent() {
        ArgumentCaptor<ReportDiscordWebhookRequest> captor = ArgumentCaptor.forClass(ReportDiscordWebhookRequest.class);
        verify(discordWebhookPort).send(captor.capture());
        return captor.getValue().content();
    }

    @Test
    @DisplayName("게시물 신고는 신고·신고자·게시물·유형·상세 설명을 순서대로 담는다")
    void buildsPostReportMessage() {
        ContentReport report = withId(7001L, ContentReport.builder()
                .targetType(ReportTargetType.POST).targetId(10001L).reporterId(1001L)
                .reportType(ReportType.COPYRIGHT).detail("무단 업로드").build());

        sender.sendReportNotification(report);

        assertThat(sentContent())
                .contains("게시물 신고")
                .containsSubsequence("7001", "1001", "10001", ReportType.COPYRIGHT.name(), "무단 업로드");
    }

    @Test
    @DisplayName("댓글 신고는 댓글 작성자와 댓글 내용 스냅샷을 담는다")
    void buildsCommentReportMessage() {
        ContentReport report = withId(8001L, ContentReport.builder()
                .targetType(ReportTargetType.COMMENT).targetId(100001L).reporterId(1001L)
                .commentWriterId(2001L).commentContent("문제 댓글").reportType(ReportType.PRIVACY).build());

        sender.sendReportNotification(report);

        assertThat(sentContent())
                .contains("댓글 신고")
                .containsSubsequence("8001", "1001", "100001", "2001", ReportType.PRIVACY.name(), "문제 댓글");
    }

    @Test
    @DisplayName("발송 성공 후에만 발송 완료로 마킹한다")
    void marksNotifiedOnlyAfterSend() {
        ContentReport report = withId(7L, ContentReport.builder()
                .targetType(ReportTargetType.POST).targetId(10L).reporterId(1L)
                .reportType(ReportType.SPAM).build());
        LocalDateTime before = LocalDateTime.now();

        sender.sendReportNotification(report);

        ArgumentCaptor<LocalDateTime> notifiedAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(contentReportRepository).markDiscordNotified(eq(7L), notifiedAt.capture());
        assertThat(notifiedAt.getValue()).isBetween(before, LocalDateTime.now());
    }

    @Test
    @DisplayName("웹훅 발송이 실패하면 마킹하지 않고 예외를 호출부로 전파한다")
    void doesNotMarkWhenSendFails() {
        ContentReport report = withId(7L, ContentReport.builder()
                .targetType(ReportTargetType.POST).targetId(10L).reporterId(1L)
                .reportType(ReportType.SPAM).build());
        doThrow(new IllegalStateException("디스코드 장애")).when(discordWebhookPort).send(any());

        assertThatThrownBy(() -> sender.sendReportNotification(report)).isInstanceOf(IllegalStateException.class);

        verify(contentReportRepository, never()).markDiscordNotified(anyLong(), any());
    }

    @Test
    @DisplayName("즉시 발송 경로는 실패해도 예외를 삼킨다")
    void asyncPathSwallowsFailure() {
        ContentReport report = withId(7L, ContentReport.builder()
                .targetType(ReportTargetType.POST).targetId(10L).reporterId(1L)
                .reportType(ReportType.SPAM).build());
        when(contentReportRepository.findById(7L)).thenReturn(Optional.of(report));
        doThrow(new IllegalStateException("디스코드 장애")).when(discordWebhookPort).send(any());

        assertThatCode(() -> sender.sendReportNotificationAsync(7L)).doesNotThrowAnyException();

        verify(contentReportRepository, never()).markDiscordNotified(anyLong(), any());
    }
}
