package com.umc.bscene.domain.report.service;

import com.umc.bscene.domain.report.dto.request.ReportDiscordWebhookRequest;
import com.umc.bscene.domain.report.entity.ContentReport;
import com.umc.bscene.domain.report.enums.ReportDiscordMessage;
import com.umc.bscene.domain.report.port.ReportDiscordWebhookPort;
import com.umc.bscene.domain.report.repository.ContentReportRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;

import java.time.LocalDateTime;

// 게시물·댓글 신고를 디스코드 웹훅으로 운영 채널에 알린다
@Slf4j
@RequiredArgsConstructor
public class ContentReportDiscordSender {

    private final ReportDiscordWebhookPort reportDiscordWebhookPort;
    private final ContentReportRepository contentReportRepository;

    // 신고 커밋 직후의 즉시 발송 경로. 실패해도 예외를 전파하지 않는다
    // - 미발송(discordNotifiedAt = null) 건은 ContentReportNotifyRetryScheduler가 재발송한다
    @Async
    public void sendReportNotificationAsync(Long contentReportId) {
        contentReportRepository.findById(contentReportId).ifPresent(report -> {
            try {
                sendReportNotification(report);
            } catch (Exception e) {
                log.warn("디스코드 게시물·댓글 신고 알림 즉시 발송 실패. 재발송 스케줄러가 처리한다. contentReportId={}", contentReportId, e);
            }
        });
    }

    // 발송 성공 시에만 발송 완료로 마킹한다. 실패 시 예외가 전파되므로 호출부가 재시도 정책을 결정한다
    public void sendReportNotification(ContentReport report) {
        reportDiscordWebhookPort.send(new ReportDiscordWebhookRequest(toMessage(report)));

        contentReportRepository.markDiscordNotified(report.getId(), LocalDateTime.now());
    }

    private String toMessage(ContentReport report) {
        return switch (report.getTargetType()) {
            case POST -> ReportDiscordMessage.POST_REPORT_EVENT.getContent().formatted(
                    report.getId(),
                    report.getReporterId(),
                    report.getTargetId(),
                    report.getReportType(),
                    report.getDetail()
            );
            case COMMENT -> ReportDiscordMessage.COMMENT_REPORT_EVENT.getContent().formatted(
                    report.getId(),
                    report.getReporterId(),
                    report.getTargetId(),
                    report.getCommentWriterId(),
                    report.getReportType(),
                    report.getCommentContent()
            );
        };
    }
}
