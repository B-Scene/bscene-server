package com.umc.bscene.domain.stream.service;

import com.umc.bscene.domain.chat.service.LiveChatRoomCloser;
import com.umc.bscene.domain.stream.dto.response.LiveAlarmToggleResponse;
import com.umc.bscene.domain.stream.entity.AudioStream;
import com.umc.bscene.domain.stream.entity.LiveAlarm;
import com.umc.bscene.domain.stream.enums.StreamStatus;
import com.umc.bscene.domain.stream.port.BandMemberPort;
import com.umc.bscene.domain.stream.port.FollowPort;
import com.umc.bscene.domain.stream.port.NotifyPort;
import com.umc.bscene.domain.stream.port.UserPort;
import com.umc.bscene.domain.stream.repository.AudioStreamRepository;
import com.umc.bscene.domain.stream.repository.LiveAlarmRepository;
import com.umc.bscene.domain.stream.repository.ReportHistoryRepository;
import com.umc.bscene.domain.stream.repository.StreamMemberRepository;
import com.umc.bscene.domain.stream.repository.StreamReplayRepository;
import com.umc.bscene.domain.stream.sse.ViewerSsePresence;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.global.config.JpaAuditingConfig;
import com.umc.bscene.global.security.util.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

/**
 * 라이브 알림 설정 동시 요청 경합 통합 테스트 (H2).
 * <p>
 * 두 요청이 모두 "알림 없음"으로 조회한 뒤 한쪽이 먼저 커밋하면, 다른 쪽 INSERT는 uk_live_alarm_stream_user에 걸린다.
 * 이때 응답은 멱등 성공(alarmSet = true)이어야 하고, 트랜잭션이 rollback-only로 남아 500이 되면 안 된다.
 * 조회 결과만 "없음"으로 고정하고 저장은 실제 리포지토리·트랜잭션으로 실행해 경합을 재현한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, StreamServiceImplLiveAlarmIntegrationTest.Collaborators.class})
// 서비스 메소드의 트랜잭션 경계를 그대로 보려면 테스트가 트랜잭션으로 감싸지 않아야 한다. 데이터는 @AfterEach에서 지운다
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("StreamServiceImpl.toggleLiveAlarm 동시 요청 (H2)")
class StreamServiceImplLiveAlarmIntegrationTest {

    @TestConfiguration
    static class Collaborators {

        // true면 다른 요청이 아직 커밋 전이라 조회에서는 알림이 없다고 본 상황을 흉내 낸다
        static final AtomicBoolean RACING = new AtomicBoolean(false);

        @Bean
        StreamService streamService(
                AudioStreamRepository audioStreamRepository,
                LiveAlarmRepository liveAlarmRepository
        ) {
            // 조회만 경합 상황에 맞게 바꾸고, 저장·삭제 등 나머지 호출은 실제 리포지토리로 위임한다
            LiveAlarmRepository racingLiveAlarmRepository =
                    mock(LiveAlarmRepository.class, AdditionalAnswers.delegatesTo(liveAlarmRepository));
            doAnswer(invocation -> RACING.get()
                    ? Optional.empty()
                    : liveAlarmRepository.findByAudioStream_IdAndUser_Id(invocation.getArgument(0), invocation.getArgument(1)))
                    .when(racingLiveAlarmRepository).findByAudioStream_IdAndUser_Id(anyLong(), anyLong());

            return new StreamServiceImpl(
                    mock(JwtUtil.class),
                    audioStreamRepository,
                    mock(StreamMemberRepository.class),
                    racingLiveAlarmRepository,
                    mock(StreamReplayRepository.class),
                    mock(ReportHistoryRepository.class),
                    mock(UserPort.class),
                    mock(StringRedisTemplate.class),
                    mock(BandMemberPort.class),
                    mock(FollowPort.class),
                    mock(NotifyPort.class),
                    mock(RestClient.class),
                    mock(ViewerSsePresence.class),
                    mock(LiveChatRoomCloser.class),
                    mock(DiscordMessageSender.class),
                    "https://hls.test",
                    "https://webrtc.test",
                    "mixer-secret"
            );
        }
    }

    @Autowired
    private StreamService streamService;

    @Autowired
    private AudioStreamRepository audioStreamRepository;

    @Autowired
    private LiveAlarmRepository liveAlarmRepository;

    @Autowired
    private UserRepository userRepository;

    private User user;
    private AudioStream scheduledLive;

    @BeforeEach
    void setUp() {
        user = userRepository.save(User.builder()
                .name("알림유저")
                .birthDate(LocalDate.of(2000, 1, 1))
                .gender(Gender.FEMALE)
                .build());
        scheduledLive = audioStreamRepository.save(AudioStream.builder()
                .broadcasterId(1L)
                .bandId(1L)
                .path("alarm-race-live")
                .title("예정 라이브")
                .status(StreamStatus.SCHEDULED)
                .scheduledAt(LocalDateTime.now().plusDays(1))
                .build());
    }

    @AfterEach
    void tearDown() {
        Collaborators.RACING.set(false);
        liveAlarmRepository.deleteAllInBatch();
        audioStreamRepository.deleteAllInBatch();
        userRepository.deleteById(user.getId());
    }

    @Test
    @DisplayName("다른 요청이 먼저 알림을 저장했으면 unique 위반을 멱등 성공으로 처리하고 행은 하나만 남는다")
    void concurrentDuplicateIsIdempotentSuccess() {
        // 먼저 커밋된 다른 요청의 알림
        liveAlarmRepository.save(LiveAlarm.builder()
                .audioStream(scheduledLive)
                .user(user)
                .build());
        Collaborators.RACING.set(true);

        LiveAlarmToggleResponse response = streamService.toggleLiveAlarm(user, scheduledLive.getId());

        assertThat(response.alarmSet()).isTrue();
        assertThat(liveAlarmRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("알림이 없으면 새로 저장한다")
    void savesAlarm() {
        LiveAlarmToggleResponse response = streamService.toggleLiveAlarm(user, scheduledLive.getId());

        assertThat(response.alarmSet()).isTrue();
        assertThat(liveAlarmRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("알림이 이미 있으면 해제한다")
    void removesExistingAlarm() {
        liveAlarmRepository.save(LiveAlarm.builder()
                .audioStream(scheduledLive)
                .user(user)
                .build());

        LiveAlarmToggleResponse response = streamService.toggleLiveAlarm(user, scheduledLive.getId());

        assertThat(response.alarmSet()).isFalse();
        assertThat(liveAlarmRepository.count()).isZero();
    }
}
