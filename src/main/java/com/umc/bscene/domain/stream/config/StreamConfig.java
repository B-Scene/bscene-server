package com.umc.bscene.domain.stream.config;

import com.umc.bscene.domain.band.port.StreamPort;
import com.umc.bscene.domain.stream.adapter.BandAdapter;
import com.umc.bscene.domain.stream.enums.code.error.StreamErrorCode;
import com.umc.bscene.domain.stream.port.*;
import com.umc.bscene.domain.stream.repository.*;
import com.umc.bscene.domain.stream.scheduler.DiscordNotifyRetryScheduler;
import com.umc.bscene.domain.stream.scheduler.ReplayExpirationScheduler;
import com.umc.bscene.domain.stream.scheduler.StreamCleanupScheduler;
import com.umc.bscene.domain.stream.scheduler.StreamReminderScheduler;
import com.umc.bscene.domain.stream.service.*;
import com.umc.bscene.domain.stream.sse.ViewerSsePresence;
import com.umc.bscene.domain.stream.sse.ViewerSseRegistry;
import com.umc.bscene.domain.chat.service.LiveChatRoomCloser;
import com.umc.bscene.global.exception.UniqueConstraintMapping;
import com.umc.bscene.global.security.util.JwtUtil;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.core.parameters.P;
import org.springframework.web.client.RestClient;
import org.springframework.web.service.registry.ImportHttpServices;
import software.amazon.awssdk.services.s3.S3Client;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;

@EnableAsync
@EnableScheduling
@ImportHttpServices(group = "discord", types = DiscordWebhookPort.class)
@Configuration
public class StreamConfig {

    @Bean
    public StreamPort bandStreamPort(
            AudioStreamRepository audioStreamRepository
    ) {
        return new BandAdapter(audioStreamRepository);
    }

    // 이름 붙인 stream unique 제약 → 에러 코드. 서비스에서 잡지 못한 위반(커밋 시점 등)을 GlobalExceptionHandler가 변환한다.
    // uk_stream_replay_s3_key·uk_live_alarm_stream_user는 서비스가 멱등 처리로 삼키고 맞는 코드도 없어 매핑하지 않는다(기본 409)
    @Bean
    public UniqueConstraintMapping streamUniqueConstraintMapping() {
        return () -> Map.of(
                "uk_audio_stream_path", StreamErrorCode.DB_CONSTRAINTS_FAILED,
                "uk_stream_member_path", StreamErrorCode.DB_CONSTRAINTS_FAILED,
                "uk_stream_member_user_stream", StreamErrorCode.CO_HOST_CONFLICT
        );
    }

    @Bean
    public RestClient mtxRestClient(
           @Value("${mediamtx.api-url}") String apiUrl
    ) {
        // 폴러(5초 주기)가 공유 스케줄러 스레드에서 호출하므로 타임아웃 필수.
        // 무제한이면 MediaMTX 무응답 시 스레드가 잡혀 하트비트·정리 등 @Scheduled 작업 전체가 멈춘다.
        // 타임아웃은 ResourceAccessException(RestClientException)으로 던져져 기존 catch에서 처리된다
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(3));

        return RestClient.builder().baseUrl(apiUrl).requestFactory(requestFactory).build();
    }

    @Bean
    public MediaMtxLivePoller mediaMtxLivePoller(
            RestClient mtxRestClient,
            StreamService streamService
    ) {
        return new MediaMtxLivePoller(mtxRestClient, streamService);
    }

    @Bean
    public ViewerSseRegistry viewerSseRegistry() {
        return new ViewerSseRegistry();
    }

    @Bean
    public ViewerSsePresence viewerSsePresence(
            ViewerSseRegistry viewerSseRegistry,
            StringRedisTemplate stringRedisTemplate,
            AudioStreamRepository audioStreamRepository
    ) {
        return new ViewerSsePresence(
                viewerSseRegistry,
                stringRedisTemplate,
                audioStreamRepository
        );
    }

    @Bean
    public DiscordMessageSender discordMessageSender(
            DiscordWebhookPort discordWebhookPort,
            ReportHistoryRepository reportHistoryRepository
    ) {
        return new DiscordMessageSender(discordWebhookPort, reportHistoryRepository);
    }

    // 즉시 발송에 실패한 디스코드 신고 알림을 재발송하는 안전망 스케줄러
    @Bean
    public DiscordNotifyRetryScheduler discordNotifyRetryScheduler(
            ReportHistoryRepository reportHistoryRepository,
            DiscordMessageSender discordMessageSender
    ) {
        return new DiscordNotifyRetryScheduler(reportHistoryRepository, discordMessageSender);
    }

    @Bean
    public StreamService streamService(
            JwtUtil jwtUtil,
            AudioStreamRepository audioStreamRepository,
            StreamMemberRepository streamMemberRepository,
            LiveAlarmRepository liveAlarmRepository,
            StreamReplayRepository streamReplayRepository,
            ReportHistoryRepository reportHistoryRepository,
            UserPort userPort,
            StringRedisTemplate stringRedisTemplate,
            BandMemberPort bandMemberPort,
            FollowPort followPort,
            NotifyPort notifyPort,
            RestClient mtxRestClient,
            ViewerSsePresence viewerSsePresence,
            LiveChatRoomCloser liveChatRoomCloser,
            DiscordMessageSender discordMessageSender,
            @Value("${mediamtx.hls-url}") String hlsUrl,
            @Value("${mediamtx.webrtc-url}") String webrtcUrl,
            @Value("${mediamtx.mixer-token:}") String mixerToken
    ) {
        return new StreamServiceImpl(
                jwtUtil,
                audioStreamRepository,
                streamMemberRepository,
                liveAlarmRepository,
                streamReplayRepository,
                reportHistoryRepository,
                userPort,
                stringRedisTemplate,
                bandMemberPort,
                followPort,
                notifyPort,
                mtxRestClient,
                viewerSsePresence,
                liveChatRoomCloser,
                discordMessageSender,
                hlsUrl,
                webrtcUrl,
                mixerToken
        );
    }

    @Bean
    public StreamCleanupScheduler streamCleanupScheduler(
            AudioStreamRepository audioStreamRepository,
            StringRedisTemplate redisTemplate
    ) {
        return new StreamCleanupScheduler(
                audioStreamRepository,
                redisTemplate
        );
    }

    // 예정 라이브 시작 30분 전 알림 발송 스케줄러
    @Bean
    public StreamReminderScheduler streamReminderScheduler(
            StreamReminderService streamReminderService
    ) {
        return new StreamReminderScheduler(streamReminderService);
    }

    // 다시보기 만료 스캔·삭제 전용 스케줄러.
    // 공용 taskScheduler는 스레드 1개를 5초 폴러 등 모든 @Scheduled 작업이 나눠 쓰므로, S3 삭제 호출로 점유하지 않도록 분리
    @Bean
    public ThreadPoolTaskScheduler replayExpirationTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("replay-expiration-");
        return scheduler;
    }

    @Bean
    public ReplayExpirationService replayExpirationService(
            StreamReplayRepository streamReplayRepository,
            AudioStreamRepository audioStreamRepository,
            S3Client s3Client,
            @Qualifier("replayExpirationTaskScheduler") TaskScheduler replayExpirationTaskScheduler,
            StringRedisTemplate stringRedisTemplate,
            DiscordMessageSender discordMessageSender,
            @Value("${object-storage.recording-bucket}") String bucket
    ) {
        return new ReplayExpirationService(
                streamReplayRepository,
                audioStreamRepository,
                s3Client,
                replayExpirationTaskScheduler,
                stringRedisTemplate,
                discordMessageSender,
                bucket,
                Clock.systemDefaultZone()
        );
    }

    // 1시간마다 72시간 보관 기간이 곧 끝나는 다시보기를 스캔해 삭제를 예약하는 스케줄러
    @Bean
    public ReplayExpirationScheduler replayExpirationScheduler(
            ReplayExpirationService replayExpirationService
    ) {
        return new ReplayExpirationScheduler(replayExpirationService);
    }
}
