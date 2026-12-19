package com.umc.bscene.domain.stream.service;

import com.umc.bscene.domain.stream.dto.ReplayFirstPostedAt;
import com.umc.bscene.domain.stream.repository.AudioStreamRepository;
import com.umc.bscene.domain.stream.repository.StreamReplayRepository;
import com.umc.bscene.support.StreamFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.scheduling.TaskScheduler;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 다시보기 72시간 만료 삭제 검증.
 * <p>
 * 핵심 불변식:
 * - 만료 기준은 라이브의 첫 게시 시각(세그먼트 createdAt 최솟값)이며, 라이브 단위로 firstPostedAt + 72h에 예약한다
 * - 스캔은 "다음 1시간 안에 만료되는" 라이브까지만 조회하고, 실행 대기 중인 라이브는 중복 예약하지 않는다
 * - 실행 시 라이브의 세그먼트를 전부 지우며, 모든 S3 삭제가 끝난 뒤에만 DB 행을 일괄 삭제한다
 * - 실패하면 예약 표시를 풀어 다음 스캔에서 재시도할 수 있다
 * - 라이브별 연속 실패 횟수를 Redis에 쌓아 상한(3회)에 닿을 때와 이후 24회마다 운영 알림을 보낸다
 * - 목록·재생의 노출 컷오프는 삭제 예약과 같은 식(firstPostedAt + 72h <= now)이다
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ReplayExpirationService")
class ReplayExpirationServiceTest {

    private static final String BUCKET = "test-bucket";
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-25T03:00:00Z"), ZONE);
    private static final LocalDateTime NOW = LocalDateTime.now(CLOCK);
    private static final Long LIVE_ID = 10L;

    @Mock
    private StreamReplayRepository streamReplayRepository;

    @Mock
    private AudioStreamRepository audioStreamRepository;

    @Mock
    private S3Client s3Client;

    @Mock
    private TaskScheduler taskScheduler;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private DiscordMessageSender discordMessageSender;

    private ReplayExpirationService service;

    private static final String FAILURE_KEY = "replay-expire-fail:" + LIVE_ID;

    @BeforeEach
    void setUp() {
        service = new ReplayExpirationService(
                streamReplayRepository, audioStreamRepository, s3Client, taskScheduler,
                redisTemplate, discordMessageSender, BUCKET, CLOCK);
    }

    /** 실패 카운트 INCR이 호출 순서대로 주어진 값을 돌려주도록 스텁한다. */
    private void givenFailureCounts(Long first, Long... rest) {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(FAILURE_KEY)).thenReturn(first, rest);
    }

    private void givenS3DeleteFails() {
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenThrow(SdkClientException.create("network down"));
    }

    private void givenExpiringLive(LocalDateTime firstPostedAt) {
        when(streamReplayRepository.findFirstPostedAtOnOrBefore(any()))
                .thenReturn(List.of(new ReplayFirstPostedAt(LIVE_ID, firstPostedAt)));
    }

    private void givenSegments() {
        when(streamReplayRepository.findAllByAudioStream_IdOrderByS3KeyAsc(LIVE_ID)).thenReturn(List.of(
                StreamFixtures.replay(1L, null, "recordings/live/a.mp4", 60, 0L),
                StreamFixtures.replay(2L, null, "recordings/live/b.mp4", 60, 0L)
        ));
    }

    private Instant instantOf(LocalDateTime dateTime) {
        return dateTime.atZone(ZONE).toInstant();
    }

    private Runnable captureScheduledTask() {
        ArgumentCaptor<Runnable> taskCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(taskScheduler).schedule(taskCaptor.capture(), any(Instant.class));
        return taskCaptor.getValue();
    }

    @Nested
    @DisplayName("스캔 및 예약")
    class Reserve {

        @Test
        @DisplayName("첫 게시 시각이 now + 1h - 72h 이하인 라이브를 조회한다 (다음 1시간 안에 만료되는 라이브)")
        void queriesLivesExpiringWithinNextHour() {
            when(streamReplayRepository.findFirstPostedAtOnOrBefore(any())).thenReturn(List.of());

            service.reserveExpiringReplays();

            verify(streamReplayRepository).findFirstPostedAtOnOrBefore(NOW.plusHours(1).minusHours(72));
            verifyNoInteractions(taskScheduler);
        }

        @Test
        @DisplayName("라이브를 첫 게시 시각 + 72h 시각으로 TaskScheduler에 예약한다")
        void schedulesLiveAtFirstPostedAtPlusRetention() {
            LocalDateTime firstPostedAt = NOW.minusHours(72).plusMinutes(30);   // 30분 뒤 만료
            givenExpiringLive(firstPostedAt);

            service.reserveExpiringReplays();

            verify(taskScheduler).schedule(any(Runnable.class), eq(instantOf(firstPostedAt.plusHours(72))));
        }

        @Test
        @DisplayName("이미 만료 시각이 지난 라이브는 과거 시각으로 예약되어 즉시 실행된다")
        void overdueLiveIsScheduledInThePast() {
            givenExpiringLive(NOW.minusHours(80));

            service.reserveExpiringReplays();

            ArgumentCaptor<Instant> runAtCaptor = ArgumentCaptor.forClass(Instant.class);
            verify(taskScheduler).schedule(any(Runnable.class), runAtCaptor.capture());
            assertThat(runAtCaptor.getValue()).isBefore(CLOCK.instant());
        }

        @Test
        @DisplayName("실행 대기 중인 라이브는 다음 스캔에서 중복 예약하지 않는다")
        void doesNotReserveTwiceWhilePending() {
            givenExpiringLive(NOW.minusHours(72));

            service.reserveExpiringReplays();
            service.reserveExpiringReplays();

            verify(taskScheduler, times(1)).schedule(any(Runnable.class), any(Instant.class));
        }

        @Test
        @DisplayName("예약이 거절되면 예약 표시를 풀어 다음 스캔에서 다시 예약한다")
        void releasesReservationWhenRejected() {
            givenExpiringLive(NOW.minusHours(72));
            when(taskScheduler.schedule(any(Runnable.class), any(Instant.class)))
                    .thenThrow(new TaskRejectedException("shutdown"))
                    .thenReturn(null);

            service.reserveExpiringReplays();
            service.reserveExpiringReplays();

            verify(taskScheduler, times(2)).schedule(any(Runnable.class), any(Instant.class));
        }
    }

    @Nested
    @DisplayName("예약된 삭제 실행")
    class Delete {

        @Test
        @DisplayName("다시보기 상태를 EXPIRED로 바꾼 뒤 라이브의 모든 세그먼트 S3 객체를 지우고 DB 행을 일괄 삭제한다")
        void deletesAllSegmentsS3ThenRows() {
            givenExpiringLive(NOW.minusHours(72));
            givenSegments();
            service.reserveExpiringReplays();

            captureScheduledTask().run();

            ArgumentCaptor<DeleteObjectRequest> requestCaptor = ArgumentCaptor.forClass(DeleteObjectRequest.class);
            InOrder order = inOrder(audioStreamRepository, s3Client, streamReplayRepository);
            order.verify(audioStreamRepository).markReplayExpired(LIVE_ID);
            order.verify(s3Client, times(2)).deleteObject(requestCaptor.capture());
            order.verify(streamReplayRepository).deleteAllByIdInBatch(List.of(1L, 2L));

            assertThat(requestCaptor.getAllValues())
                    .extracting(DeleteObjectRequest::bucket, DeleteObjectRequest::key)
                    .containsExactly(
                            tuple(BUCKET, "recordings/live/a.mp4"),
                            tuple(BUCKET, "recordings/live/b.mp4")
                    );

            // 삭제에 성공하면 연속 실패 횟수를 지우고 알림은 보내지 않는다
            verify(redisTemplate).delete(FAILURE_KEY);
            verifyNoInteractions(discordMessageSender);
        }

        @Test
        @DisplayName("S3 삭제가 중간에 실패하면 DB 행을 하나도 지우지 않고(상태는 EXPIRED로 유지돼 노출되지 않음), 다음 스캔에서 다시 예약된다")
        void keepsAllRowsAndAllowsRetryWhenS3DeleteFails() {
            givenExpiringLive(NOW.minusHours(72));
            givenSegments();
            when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                    .thenReturn(DeleteObjectResponse.builder().build())
                    .thenThrow(SdkClientException.create("network down"));
            givenFailureCounts(1L);

            service.reserveExpiringReplays();
            captureScheduledTask().run();

            verify(audioStreamRepository).markReplayExpired(LIVE_ID);
            verify(streamReplayRepository, never()).deleteAllByIdInBatch(anyIterable());

            service.reserveExpiringReplays();
            verify(taskScheduler, times(2)).schedule(any(Runnable.class), any(Instant.class));
        }

        @Test
        @DisplayName("실행 시점에 세그먼트가 이미 없으면 아무것도 지우지 않는다")
        void doesNothingWhenSegmentsAlreadyGone() {
            givenExpiringLive(NOW.minusHours(72));
            when(streamReplayRepository.findAllByAudioStream_IdOrderByS3KeyAsc(LIVE_ID)).thenReturn(List.of());
            service.reserveExpiringReplays();

            captureScheduledTask().run();

            verifyNoInteractions(s3Client, audioStreamRepository);
            verify(streamReplayRepository, never()).deleteAllByIdInBatch(anyIterable());
        }

        @Test
        @DisplayName("EXPIRED 표시가 실패하면 S3·DB를 지우지 않고 다음 스캔에서 다시 예약된다")
        void skipsDeletionAndAllowsRetryWhenMarkExpiredFails() {
            givenExpiringLive(NOW.minusHours(72));
            givenSegments();
            when(audioStreamRepository.markReplayExpired(LIVE_ID))
                    .thenThrow(new QueryTimeoutException("db timeout"));
            givenFailureCounts(1L);

            service.reserveExpiringReplays();
            captureScheduledTask().run();

            verifyNoInteractions(s3Client);
            verify(streamReplayRepository, never()).deleteAllByIdInBatch(anyIterable());

            service.reserveExpiringReplays();
            verify(taskScheduler, times(2)).schedule(any(Runnable.class), any(Instant.class));
        }
    }

    @Nested
    @DisplayName("삭제 실패 횟수와 운영 알림")
    class DeleteFailureAlert {

        @Test
        @DisplayName("삭제가 실패하면 라이브별 실패 횟수를 Redis에 1 올리고 TTL을 갱신하며, 상한 전에는 알리지 않는다")
        void countsFailureInRedisWithoutAlertBelowThreshold() {
            givenSegments();
            givenS3DeleteFails();
            givenFailureCounts(1L, 2L);

            service.deleteExpired(LIVE_ID);
            service.deleteExpired(LIVE_ID);

            verify(valueOperations, times(2)).increment(FAILURE_KEY);
            verify(redisTemplate, times(2)).expire(FAILURE_KEY, ReplayExpirationService.DELETE_FAILURE_KEY_TTL);
            verify(streamReplayRepository, never()).deleteAllByIdInBatch(anyIterable());
            verifyNoInteractions(discordMessageSender);
        }

        @Test
        @DisplayName("연속 실패가 상한(3회)에 닿으면 라이브 id·횟수·오류 요약으로 디스코드 운영 알림을 한 번 보낸다")
        void alertsOnceWhenReachingThreshold() {
            givenSegments();
            givenS3DeleteFails();
            givenFailureCounts(3L, 4L);

            service.deleteExpired(LIVE_ID);
            service.deleteExpired(LIVE_ID);

            ArgumentCaptor<String> summaryCaptor = ArgumentCaptor.forClass(String.class);
            verify(discordMessageSender, times(1))
                    .sendReplayExpirationFailureAlertAsync(eq(LIVE_ID), eq(3L), summaryCaptor.capture());
            assertThat(summaryCaptor.getValue()).contains("SdkClientException", "network down");
        }

        @Test
        @DisplayName("TTL 갱신(expire)이 실패해도 상한에 닿은 횟수의 알림은 빠지지 않는다")
        void alertsEvenWhenExpireFails() {
            givenSegments();
            givenS3DeleteFails();
            givenFailureCounts(3L);
            when(redisTemplate.expire(FAILURE_KEY, ReplayExpirationService.DELETE_FAILURE_KEY_TTL))
                    .thenThrow(new RedisConnectionFailureException("redis down"));

            service.deleteExpired(LIVE_ID);

            verify(discordMessageSender).sendReplayExpirationFailureAlertAsync(eq(LIVE_ID), eq(3L), anyString());
        }

        @Test
        @DisplayName("Redis 장애로 횟수를 못 세도 예외가 새지 않고, 예약 표시가 풀려 다음 스캔에서 다시 예약된다")
        void redisFailureDoesNotBlockRetry() {
            givenExpiringLive(NOW.minusHours(72));
            givenSegments();
            givenS3DeleteFails();
            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.increment(FAILURE_KEY))
                    .thenThrow(new RedisConnectionFailureException("redis down"));

            service.reserveExpiringReplays();
            captureScheduledTask().run();
            service.reserveExpiringReplays();

            verify(taskScheduler, times(2)).schedule(any(Runnable.class), any(Instant.class));
            verifyNoInteractions(discordMessageSender);
        }

        @Test
        @DisplayName("실패 횟수 초기화(Redis 삭제)가 실패해도 성공한 삭제를 실패로 세지 않는다")
        void clearFailureDoesNotCountAsDeleteFailure() {
            givenSegments();
            when(redisTemplate.delete(FAILURE_KEY)).thenThrow(new RedisConnectionFailureException("redis down"));

            service.deleteExpired(LIVE_ID);

            verify(streamReplayRepository).deleteAllByIdInBatch(List.of(1L, 2L));
            verify(redisTemplate, never()).opsForValue();
            verify(discordMessageSender, never()).sendReplayExpirationFailureAlertAsync(anyLong(), anyLong(), anyString());
        }

        @ParameterizedTest(name = "연속 실패 {0}회 → 알림 {1}")
        @CsvSource({
                "1, false",
                "2, false",
                "3, true",     // 첫 알림
                "4, false",
                "26, false",
                "27, true",    // 첫 알림 후 24회(약 하루) 뒤 재알림
                "51, true"
        })
        void alertsAtThresholdAndEveryRealertInterval(long failures, boolean expected) {
            assertThat(ReplayExpirationService.shouldAlert(failures)).isEqualTo(expected);
        }
    }

    @Nested
    @DisplayName("노출 컷오프")
    class RetentionCutoff {

        @Test
        @DisplayName("컷오프는 now - 72h이고, 첫 게시 시각이 컷오프와 같으면 만료(삭제 예약 시각과 같은 경계)다")
        void cutoffMatchesDeletionBoundary() {
            assertThat(ReplayExpirationService.retentionCutoff(NOW)).isEqualTo(NOW.minusHours(72));

            assertThat(ReplayExpirationService.isExpired(NOW.minusHours(72), NOW)).isTrue();
            assertThat(ReplayExpirationService.isExpired(NOW.minusHours(73), NOW)).isTrue();
            assertThat(ReplayExpirationService.isExpired(NOW.minusHours(72).plusSeconds(1), NOW)).isFalse();
        }
    }
}
