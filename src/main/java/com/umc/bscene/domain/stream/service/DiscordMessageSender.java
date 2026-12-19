package com.umc.bscene.domain.stream.service;

import com.umc.bscene.domain.stream.dto.request.DiscordWebhookRequest;
import com.umc.bscene.domain.stream.entity.mapper.ReportHistory;
import com.umc.bscene.domain.stream.enums.DiscordEventMessage;
import com.umc.bscene.domain.stream.port.DiscordWebhookPort;
import com.umc.bscene.domain.stream.repository.ReportHistoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;

import java.time.LocalDateTime;

@Slf4j
@RequiredArgsConstructor
public class DiscordMessageSender {

    private final DiscordWebhookPort discordWebhookPort;
    private final ReportHistoryRepository reportHistoryRepository;

    // 신고 커밋 직후의 즉시 발송 경로. 실패해도 예외를 전파하지 않는다
    // - 미발송(discordNotifiedAt = null) 건은 DiscordNotifyRetryScheduler가 재발송한다
    @Async
    public void sendReportNotificationAsync(Long reportHistoryId) {
        reportHistoryRepository.findById(reportHistoryId).ifPresent(reportHistory -> {
            try {
                sendReportNotification(reportHistory);
            } catch (Exception e) {
                log.warn("디스코드 신고 알림 즉시 발송 실패. 재발송 스케줄러가 처리한다. reportHistoryId={}", reportHistoryId, e);
            }
        });
    }

    // 발송 성공 시에만 발송 완료로 마킹한다. 실패 시 예외가 전파되므로 호출부가 재시도 정책을 결정한다
    public void sendReportNotification(ReportHistory reportHistory) {
        discordWebhookPort.send(DiscordWebhookRequest.of(
                DiscordEventMessage.USER_REPORT_EVENT,
                reportHistory.getReporterId(),
                reportHistory.getTargetUser().getId(),
                reportHistory.getReportType(),
                reportHistory.getChatMessage(),
                reportHistory.getComment()
        ));

        reportHistoryRepository.markDiscordNotified(reportHistory.getId(), LocalDateTime.now());
    }

    // 다시보기 만료 삭제 반복 실패 운영 알림. 만료 삭제 스레드(2개 풀)가 웹훅 지연에 묶이지 않도록 비동기로 보내고,
    // 실패해도 예외를 전파하지 않는다 (실패가 계속되면 ReplayExpirationService가 재알림 주기에 다시 보낸다)
    @Async
    public void sendReplayExpirationFailureAlertAsync(Long audioStreamId, long failureCount, String errorSummary) {
        try {
            discordWebhookPort.send(DiscordWebhookRequest.of(
                    DiscordEventMessage.REPLAY_EXPIRATION_DELETE_FAILED,
                    audioStreamId,
                    failureCount,
                    errorSummary
            ));
        } catch (Exception e) {
            log.error("디스코드 다시보기 만료 삭제 실패 알림 발송 실패 audioStreamId={}", audioStreamId, e);
        }
    }
}
