package com.umc.bscene.domain.stream.scheduler;

import com.umc.bscene.domain.stream.repository.AudioStreamRepository;
import com.umc.bscene.domain.stream.service.StreamService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;

@RequiredArgsConstructor
public class StreamCleanupScheduler {

    private final AudioStreamRepository audioStreamRepository;
    private final StreamService streamService;

    private static final Duration GRACE = Duration.ofSeconds(30);

    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void cancelAbandonedScheduled() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime threshold = now.minus(GRACE);

        // 조건부 벌크 UPDATE라 스케줄러가 엔티티를 읽은 사이 송출자가 진입(OPEN 전환)해도 덮어쓰지 않는다
        // (status = SCHEDULED 조건이 DB에서 원자적으로 검사됨)
        audioStreamRepository.cancelAbandonedScheduled(threshold, now);
    }

    @Scheduled(fixedDelay = 60_000)
    public void closeAbandonedOpen() {
        // 종료 처리(채팅·SSE 종료 알림, 남은 WHIP kick)가 수동 종료·폴러와 같은 경로를 타도록 서비스에 위임한다.
        // 트랜잭션과 커밋 후 알림 등록도 서비스가 맡는다
        streamService.closeAbandonedLives(LocalDateTime.now().minus(GRACE));
    }
}
