package com.umc.bscene.domain.report.config;

import com.umc.bscene.domain.report.port.PostPort;
import com.umc.bscene.domain.report.port.ReportDiscordWebhookPort;
import com.umc.bscene.domain.report.repository.ContentReportRepository;
import com.umc.bscene.domain.report.scheduler.ContentReportNotifyRetryScheduler;
import com.umc.bscene.domain.report.service.ContentReportDiscordSender;
import com.umc.bscene.domain.report.service.ContentReportService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.service.registry.ImportHttpServices;

@EnableAsync
@EnableScheduling
@ImportHttpServices(group = "discord", types = ReportDiscordWebhookPort.class)
@Configuration
public class ReportConfig {

    @Bean
    public ContentReportDiscordSender contentReportDiscordSender(
            ReportDiscordWebhookPort reportDiscordWebhookPort,
            ContentReportRepository contentReportRepository
    ) {
        return new ContentReportDiscordSender(reportDiscordWebhookPort, contentReportRepository);
    }

    // 즉시 발송에 실패한 게시물·댓글 신고 디스코드 알림을 재발송하는 안전망 스케줄러
    @Bean
    public ContentReportNotifyRetryScheduler contentReportNotifyRetryScheduler(
            ContentReportRepository contentReportRepository,
            ContentReportDiscordSender contentReportDiscordSender
    ) {
        return new ContentReportNotifyRetryScheduler(contentReportRepository, contentReportDiscordSender);
    }

    @Bean
    public ContentReportService contentReportService(
            ContentReportRepository contentReportRepository,
            PostPort reportPostPort,
            ContentReportDiscordSender contentReportDiscordSender
    ) {
        return new ContentReportService(contentReportRepository, reportPostPort, contentReportDiscordSender);
    }
}
