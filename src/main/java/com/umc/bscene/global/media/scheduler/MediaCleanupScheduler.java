package com.umc.bscene.global.media.scheduler;

import com.umc.bscene.global.media.service.MediaCleanupService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

// media.cleanup.enabled=false면 정리를 멈춘다 (운영 DB 사본으로 로컬 서버를 띄울 때 운영 파일을 지우지 않도록)
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "media.cleanup.enabled", havingValue = "true", matchIfMissing = true)
public class MediaCleanupScheduler {

    private final MediaCleanupService mediaCleanupService;

    // S3 호출이 공용 스케줄러 스레드를 잡지 않도록 전용 스케줄러에서 10분마다 실행
    @Scheduled(initialDelay = 120_000, fixedDelay = 600_000, scheduler = "mediaCleanupTaskScheduler")
    public void cleanUp() {
        mediaCleanupService.processDue(LocalDateTime.now());
    }
}
