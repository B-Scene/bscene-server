package com.umc.bscene.domain.stream.scheduler;

import com.umc.bscene.domain.stream.repository.AudioStreamRepository;
import com.umc.bscene.domain.stream.service.StreamService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 방치된 라이브 정리 스케줄러 검증.
 * <p>
 * 핵심 불변식:
 * - 유예 시간(30초)이 지난 건만 정리 대상이다
 * - OPEN 방치 라이브의 종료는 직접 하지 않고 서비스(closeAbandonedLives)에 위임해,
 *   수동 종료·폴러와 같은 종료 처리(채팅·SSE 알림, WHIP kick)를 타게 한다.
 *   라이브 키 생존 판정과 종료 처리 자체는 StreamServiceImplRoomTest에서 검증한다
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("StreamCleanupScheduler")
class StreamCleanupSchedulerTest {

    private static final Duration GRACE = Duration.ofSeconds(30);

    @Mock
    private AudioStreamRepository audioStreamRepository;

    @Mock
    private StreamService streamService;

    @Captor
    private ArgumentCaptor<LocalDateTime> thresholdCaptor;

    @Captor
    private ArgumentCaptor<LocalDateTime> nowCaptor;

    private StreamCleanupScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new StreamCleanupScheduler(audioStreamRepository, streamService);
    }

    @Nested
    @DisplayName("cancelAbandonedScheduled()")
    class CancelAbandonedScheduled {

        @Test
        @DisplayName("현재 시각과 30초 유예를 뺀 임계 시각을 벌크 UPDATE에 넘긴다")
        void passesNowAndThirtySecondThreshold() {
            LocalDateTime before = LocalDateTime.now();

            scheduler.cancelAbandonedScheduled();

            LocalDateTime after = LocalDateTime.now();
            verify(audioStreamRepository).cancelAbandonedScheduled(thresholdCaptor.capture(), nowCaptor.capture());

            LocalDateTime threshold = thresholdCaptor.getValue();
            LocalDateTime now = nowCaptor.getValue();
            assertThat(Duration.between(threshold, now)).isEqualTo(GRACE);
            assertThat(now).isBetween(before, after);
            assertThat(threshold).isBetween(before.minus(GRACE), after.minus(GRACE));
        }

        @Test
        @DisplayName("라이브 종료 경로(서비스)는 건드리지 않는다 (DB 벌크 UPDATE 단독 경로)")
        void doesNotTouchCloseFlow() {
            scheduler.cancelAbandonedScheduled();

            verifyNoInteractions(streamService);
        }
    }

    @Nested
    @DisplayName("closeAbandonedOpen()")
    class CloseAbandonedOpen {

        @Test
        @DisplayName("30초 유예를 뺀 임계 시각으로 서비스의 방치 라이브 종료에 위임한다")
        void delegatesWithThirtySecondThreshold() {
            LocalDateTime before = LocalDateTime.now();

            scheduler.closeAbandonedOpen();

            LocalDateTime after = LocalDateTime.now();
            verify(streamService).closeAbandonedLives(thresholdCaptor.capture());
            assertThat(thresholdCaptor.getValue()).isBetween(before.minus(GRACE), after.minus(GRACE));
        }

        @Test
        @DisplayName("엔티티를 직접 조회·종료하지 않는다 (종료 처리가 서비스 공통 경로를 벗어나지 않게)")
        void doesNotCloseStreamsDirectly() {
            scheduler.closeAbandonedOpen();

            verifyNoInteractions(audioStreamRepository);
        }
    }
}
