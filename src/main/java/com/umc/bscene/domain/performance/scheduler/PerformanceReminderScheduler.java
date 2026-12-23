package com.umc.bscene.domain.performance.scheduler;

import com.umc.bscene.domain.performance.service.PerformanceReminderService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.LocalDateTime;
import java.time.ZoneId;

@RequiredArgsConstructor
public class PerformanceReminderScheduler {

    private static final ZoneId SERVICE_ZONE = ZoneId.of("Asia/Seoul");

    private final PerformanceReminderService performanceReminderService;

    // 매분 정각에 공연 사전 알림(공연 3일 전 00시) 발송 대상을 확인
    // 하루 한 번이 아니라 매분 확인하는 이유 : 발송 시각에 서버가 배포·재시작 중이어도 그날 알림이 빠지지 않게 하기 위함
    @Scheduled(cron = "0 * * * * *", zone = "Asia/Seoul")
    public void sendUpcomingPerformanceReminders() {
        LocalDateTime now = LocalDateTime.now(SERVICE_ZONE);
        performanceReminderService.sendUpcomingReminders(now);
    }
}