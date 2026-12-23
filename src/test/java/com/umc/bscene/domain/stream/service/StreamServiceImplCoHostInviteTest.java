package com.umc.bscene.domain.stream.service;

import com.umc.bscene.domain.chat.service.LiveChatRoomCloser;
import com.umc.bscene.domain.stream.dto.StreamPushMessage;
import com.umc.bscene.domain.stream.dto.response.BandSummaryResponse;
import com.umc.bscene.domain.stream.dto.response.StreamRoomResponse;
import com.umc.bscene.domain.stream.entity.AudioStream;
import com.umc.bscene.domain.stream.entity.mapper.StreamMember;
import com.umc.bscene.domain.stream.enums.StreamMemberStatus;
import com.umc.bscene.domain.stream.enums.StreamStatus;
import com.umc.bscene.domain.stream.enums.code.error.StreamErrorCode;
import com.umc.bscene.domain.stream.exception.StreamException;
import com.umc.bscene.domain.stream.policy.CoHostPolicy;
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
import com.umc.bscene.global.notification.enums.NotificationSettingType;
import com.umc.bscene.global.notification.message.PushMessage;
import com.umc.bscene.global.security.util.JwtUtil;
import com.umc.bscene.support.StreamFixtures;
import com.umc.bscene.support.TxSyncSupport;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.web.client.RestClient;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 방송 중(OPEN) 송출자의 공동 진행자 직접 초대 단위 테스트.
 * <p>
 * 핵심 불변식:
 * - 라이브 행을 X-lock으로 먼저 잡고, 송출자 본인 → 활성 밴드 → OPEN → 후보 순으로 검증한다
 * - 기존 행 상태별 처리: ACCEPTED·INVITED·REQUESTED는 409, REJECTED는 INVITED로 재초대, 행이 없으면 INVITED로 삽입
 * - 초대 푸시는 예약 라이브 초대와 같은 메시지로 커밋 이후에만 보낸다
 * - 초대만 받은(INVITED) 멤버는 수락 전에 송출자로 입장할 수 없다 (11/19 회의 알려진 문제 ① 회귀 방지)
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("StreamServiceImpl 방송 중 공동 진행자 초대")
class StreamServiceImplCoHostInviteTest {

    private static final String HLS_URL = "https://hls.test";
    private static final String WEBRTC_URL = "https://webrtc.test";

    @Mock private JwtUtil jwtUtil;
    @Mock private AudioStreamRepository audioStreamRepository;
    @Mock private StreamMemberRepository streamMemberRepository;
    @Mock private LiveAlarmRepository liveAlarmRepository;
    @Mock private StreamReplayRepository streamReplayRepository;
    @Mock private ReportHistoryRepository reportHistoryRepository;
    @Mock private UserPort userPort;
    @Mock private StringRedisTemplate redisTemplate;
    @Mock private BandMemberPort bandMemberPort;
    @Mock private FollowPort followPort;
    @Mock private NotifyPort notifyPort;
    @Mock private RestClient mtxRestClient;
    @Mock private ViewerSsePresence viewerSsePresence;
    @Mock private LiveChatRoomCloser liveChatRoomCloser;
    @Mock private DiscordMessageSender discordMessageSender;

    @Mock private ZSetOperations<String, String> zSetOperations;

    @Captor private ArgumentCaptor<List<Long>> receiverCaptor;
    @Captor private ArgumentCaptor<PushMessage> messageCaptor;
    @Captor private ArgumentCaptor<Collection<Long>> coHostIdsCaptor;

    private StreamServiceImpl service;

    private static final Long LIVE_ID = 1L;
    private static final Long BROADCASTER_ID = 10L;
    private static final Long BAND_ID = 100L;
    private static final Long INVITEE_ID = 20L;
    private static final Long MEMBER_ROW_ID = 902L;

    @BeforeEach
    void setUp() {
        service = new StreamServiceImpl(
                jwtUtil,
                audioStreamRepository,
                streamMemberRepository,
                liveAlarmRepository,
                streamReplayRepository,
                reportHistoryRepository,
                userPort,
                redisTemplate,
                bandMemberPort,
                followPort,
                notifyPort,
                mtxRestClient,
                viewerSsePresence,
                liveChatRoomCloser,
                discordMessageSender,
                HLS_URL,
                WEBRTC_URL,
                "mixer-secret"
        );
        TxSyncSupport.begin();
    }

    @AfterEach
    void tearDown() {
        TxSyncSupport.end();
    }

    private static void assertStreamError(ThrowingCallable callable, StreamErrorCode expected) {
        assertThatThrownBy(callable)
                .isInstanceOf(StreamException.class)
                .hasFieldOrPropertyWithValue("baseResponseCode", expected);
    }

    private AudioStream openStream() {
        return StreamFixtures.stream(LIVE_ID, BROADCASTER_ID, BAND_ID, StreamStatus.OPEN);
    }

    private StreamMember inviteeRow(AudioStream stream, StreamMemberStatus status) {
        return StreamFixtures.member(MEMBER_ROW_ID, StreamFixtures.bandUser(INVITEE_ID), stream, status);
    }

    /** 잠금 조회로 OPEN 라이브를 돌려주고, 송출자 활성 밴드 검증과 후보 목록(송출자 OWNER 행 포함)을 통과시킨다. */
    private AudioStream givenOpenStreamWithCandidates() {
        AudioStream stream = openStream();
        when(audioStreamRepository.findByIdForUpdate(LIVE_ID)).thenReturn(Optional.of(stream));
        when(bandMemberPort.isActiveRegularMemberOfBand(BAND_ID, BROADCASTER_ID)).thenReturn(true);
        when(bandMemberPort.getCoHostCandidatesByBandId(BAND_ID)).thenReturn(List.of(
                StreamFixtures.candidate(BROADCASTER_ID, 1L),
                StreamFixtures.candidate(INVITEE_ID, 2L)
        ));
        return stream;
    }

    private void givenBandSummary() {
        when(bandMemberPort.getBandSummaryByBandId(BAND_ID))
                .thenReturn(Optional.of(new BandSummaryResponse(BAND_ID, "밴드명")));
    }

    /** 커밋 이후에만 초대받은 멤버 한 명에게 예약 라이브 초대와 같은 푸시가 가는지 확인한다. */
    private void assertInvitationPushSentOnlyAfterCommit() {
        verifyNoInteractions(notifyPort);

        TxSyncSupport.triggerAfterCommit();

        verify(notifyPort).notify(receiverCaptor.capture(), messageCaptor.capture());
        assertThat(receiverCaptor.getValue()).containsExactly(INVITEE_ID);
        StreamPushMessage message = (StreamPushMessage) messageCaptor.getValue();
        assertThat(message).isEqualTo(StreamPushMessage.coHostInvited("밴드명", "title-" + LIVE_ID, LIVE_ID));
        assertThat(message.settingType()).isEqualTo(NotificationSettingType.BAND_LIVE_CO_HOST_INVITATION);
    }

    @Nested
    @DisplayName("권한·상태 검증")
    class ValidationTest {

        @Test
        @DisplayName("라이브 행은 X-lock 조회로 가져오고, 없으면 AUDIO_STREAM_NOT_FOUND를 던진다")
        void notFound() {
            when(audioStreamRepository.findByIdForUpdate(LIVE_ID)).thenReturn(Optional.empty());

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID),
                    StreamErrorCode.AUDIO_STREAM_NOT_FOUND);

            verify(audioStreamRepository, never()).findById(anyLong());
        }

        @Test
        @DisplayName("[공격] 송출자(오너)가 아니면 공동 진행자여도 초대할 수 없고 후보·멤버 상태도 열거되지 않는다")
        void nonOwnerCannotInvite() {
            when(audioStreamRepository.findByIdForUpdate(LIVE_ID)).thenReturn(Optional.of(openStream()));

            assertStreamError(() -> service.inviteCoHost(21L, LIVE_ID, INVITEE_ID), StreamErrorCode.FORBIDDEN_REQUEST);

            verifyNoInteractions(bandMemberPort, streamMemberRepository, notifyPort);
        }

        @Test
        @DisplayName("[공격] 타 밴드 프로필로 전환한 송출자는 초대할 수 없다")
        void ownerWithSwitchedBandProfileRejected() {
            when(audioStreamRepository.findByIdForUpdate(LIVE_ID)).thenReturn(Optional.of(openStream()));
            when(bandMemberPort.isActiveRegularMemberOfBand(BAND_ID, BROADCASTER_ID)).thenReturn(false);

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID),
                    StreamErrorCode.FORBIDDEN_REQUEST);

            verifyNoInteractions(streamMemberRepository, notifyPort);
        }

        @ParameterizedTest(name = "{0} 라이브에서는 방송 중 초대를 할 수 없다")
        @EnumSource(value = StreamStatus.class, names = {"SCHEDULED", "CLOSED", "CANCELED"})
        void notOpenRejected(StreamStatus status) {
            when(audioStreamRepository.findByIdForUpdate(LIVE_ID))
                    .thenReturn(Optional.of(StreamFixtures.stream(LIVE_ID, BROADCASTER_ID, BAND_ID, status)));
            when(bandMemberPort.isActiveRegularMemberOfBand(BAND_ID, BROADCASTER_ID)).thenReturn(true);

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID),
                    StreamErrorCode.AUDIO_STREAM_NOT_LIVE);

            verifyNoInteractions(streamMemberRepository, notifyPort);
        }

        @Test
        @DisplayName("[공격] 라이브 밴드의 후보가 아닌 유저는 INVALID_CO_HOST로 거부된다")
        void nonCandidateRejected() {
            givenOpenStreamWithCandidates();

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, 999L),
                    StreamErrorCode.INVALID_CO_HOST);

            verifyNoInteractions(streamMemberRepository, notifyPort);
        }

        @Test
        @DisplayName("[공격] 후보 목록에 OWNER로 들어 있는 송출자 본인은 초대할 수 없다")
        void selfInviteRejected() {
            givenOpenStreamWithCandidates();

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, BROADCASTER_ID),
                    StreamErrorCode.INVALID_CO_HOST);

            verifyNoInteractions(streamMemberRepository, notifyPort);
        }
    }

    @Nested
    @DisplayName("기존 행 상태별 처리")
    class ExistingRowTest {

        @Test
        @DisplayName("이미 확정(ACCEPTED)된 멤버는 CO_HOST_ALREADY_ACCEPTED로 거부된다")
        void acceptedRejected() {
            AudioStream stream = givenOpenStreamWithCandidates();
            when(streamMemberRepository.findWithStreamByLiveIdAndUserId(LIVE_ID, INVITEE_ID))
                    .thenReturn(Optional.of(inviteeRow(stream, StreamMemberStatus.ACCEPTED)));

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID),
                    StreamErrorCode.CO_HOST_ALREADY_ACCEPTED);

            assertThat(TxSyncSupport.registeredCount()).isZero();
        }

        @Test
        @DisplayName("이미 초대(INVITED)한 멤버는 CO_HOST_ALREADY_INVITED로 거부되고 푸시를 다시 보내지 않는다")
        void invitedRejected() {
            AudioStream stream = givenOpenStreamWithCandidates();
            when(streamMemberRepository.findWithStreamByLiveIdAndUserId(LIVE_ID, INVITEE_ID))
                    .thenReturn(Optional.of(inviteeRow(stream, StreamMemberStatus.INVITED)));

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID),
                    StreamErrorCode.CO_HOST_ALREADY_INVITED);

            verify(streamMemberRepository, never()).transitionStatus(anyLong(), any(), any());
            assertThat(TxSyncSupport.registeredCount()).isZero();
        }

        @Test
        @DisplayName("업그레이드를 먼저 요청(REQUESTED)한 멤버는 초대로 덮지 않고 수락 API로 안내한다")
        void requestedRejectedWithoutOverwriting() {
            AudioStream stream = givenOpenStreamWithCandidates();
            when(streamMemberRepository.findWithStreamByLiveIdAndUserId(LIVE_ID, INVITEE_ID))
                    .thenReturn(Optional.of(inviteeRow(stream, StreamMemberStatus.REQUESTED)));

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID),
                    StreamErrorCode.CO_HOST_UPGRADE_ALREADY_REQUESTED);

            verify(streamMemberRepository, never()).transitionStatus(anyLong(), any(), any());
            assertThat(TxSyncSupport.registeredCount()).isZero();
        }

        @Test
        @DisplayName("과거 거절(REJECTED)한 멤버는 REJECTED→INVITED 원자 전이로 재초대하고 커밋 후 푸시를 보낸다")
        void rejectedReinvited() {
            AudioStream stream = givenOpenStreamWithCandidates();
            givenBandSummary();
            when(streamMemberRepository.findWithStreamByLiveIdAndUserId(LIVE_ID, INVITEE_ID))
                    .thenReturn(Optional.of(inviteeRow(stream, StreamMemberStatus.REJECTED)));
            when(streamMemberRepository.transitionStatus(
                    MEMBER_ROW_ID, StreamMemberStatus.REJECTED, StreamMemberStatus.INVITED)).thenReturn(1);

            service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID);

            verify(streamMemberRepository, never()).save(any(StreamMember.class));
            assertInvitationPushSentOnlyAfterCommit();
        }

        @Test
        @DisplayName("[공격] 재초대 전이가 경합(업그레이드 요청 등)에서 지면 CO_HOST_CONFLICT이고 푸시 훅을 등록하지 않는다")
        void rejectedTransitionRaceLost() {
            AudioStream stream = givenOpenStreamWithCandidates();
            when(streamMemberRepository.findWithStreamByLiveIdAndUserId(LIVE_ID, INVITEE_ID))
                    .thenReturn(Optional.of(inviteeRow(stream, StreamMemberStatus.REJECTED)));
            when(streamMemberRepository.transitionStatus(
                    MEMBER_ROW_ID, StreamMemberStatus.REJECTED, StreamMemberStatus.INVITED)).thenReturn(0);

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID),
                    StreamErrorCode.CO_HOST_CONFLICT);

            assertThat(TxSyncSupport.registeredCount()).isZero();
        }
    }

    @Nested
    @DisplayName("신규 초대")
    class NewInvitationTest {

        @Test
        @DisplayName("행이 없으면 INVITED로 저장하고, 커밋 후에만 초대받은 멤버에게 공동 진행 초대 푸시를 보낸다")
        void savesInvitedAndNotifiesAfterCommit() {
            givenOpenStreamWithCandidates();
            givenBandSummary();
            User invitee = StreamFixtures.bandUser(INVITEE_ID);
            when(streamMemberRepository.findWithStreamByLiveIdAndUserId(LIVE_ID, INVITEE_ID))
                    .thenReturn(Optional.empty());
            when(userPort.findAllByIds(Set.of(INVITEE_ID))).thenReturn(List.of(invitee));

            service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID);

            ArgumentCaptor<StreamMember> captor = ArgumentCaptor.forClass(StreamMember.class);
            verify(streamMemberRepository).save(captor.capture());
            assertThat(captor.getValue().getUser()).isSameAs(invitee);
            assertThat(captor.getValue().getAudioStream().getId()).isEqualTo(LIVE_ID);
            assertThat(captor.getValue().getStatus()).isEqualTo(StreamMemberStatus.INVITED);

            assertInvitationPushSentOnlyAfterCommit();
        }

        @Test
        @DisplayName("송출자를 뺀 INVITED·ACCEPTED 인원이 상한에 닿았으면 CO_HOST_LIMIT_EXCEEDED로 거부하고 저장하지 않는다")
        void capacityExceededRejected() {
            givenOpenStreamWithCandidates();
            when(streamMemberRepository.findWithStreamByLiveIdAndUserId(LIVE_ID, INVITEE_ID))
                    .thenReturn(Optional.empty());
            when(streamMemberRepository.countCoHostsByStatuses(
                    LIVE_ID, BROADCASTER_ID, List.of(StreamMemberStatus.INVITED, StreamMemberStatus.ACCEPTED)))
                    .thenReturn((long) CoHostPolicy.MAX_CO_HOSTS);

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID),
                    StreamErrorCode.CO_HOST_LIMIT_EXCEEDED);

            verify(streamMemberRepository, never()).save(any(StreamMember.class));
            assertThat(TxSyncSupport.registeredCount()).isZero();
        }

        @Test
        @DisplayName("검증 후 유저가 사라졌으면 FK 예외 대신 INVALID_CO_HOST로 응답한다")
        void deletedInviteeRejected() {
            givenOpenStreamWithCandidates();
            when(streamMemberRepository.findWithStreamByLiveIdAndUserId(LIVE_ID, INVITEE_ID))
                    .thenReturn(Optional.empty());
            when(userPort.findAllByIds(Set.of(INVITEE_ID))).thenReturn(List.of());

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID),
                    StreamErrorCode.INVALID_CO_HOST);

            verify(streamMemberRepository, never()).save(any(StreamMember.class));
            assertThat(TxSyncSupport.registeredCount()).isZero();
        }

        @Test
        @DisplayName("[공격] 같은 멤버의 업그레이드 요청이 먼저 삽입되면 unique 제약 위반을 CO_HOST_CONFLICT로 바꾼다")
        void concurrentInsertRejected() {
            givenOpenStreamWithCandidates();
            when(streamMemberRepository.findWithStreamByLiveIdAndUserId(LIVE_ID, INVITEE_ID))
                    .thenReturn(Optional.empty());
            when(userPort.findAllByIds(Set.of(INVITEE_ID))).thenReturn(List.of(StreamFixtures.bandUser(INVITEE_ID)));
            when(streamMemberRepository.save(any(StreamMember.class)))
                    .thenThrow(new DataIntegrityViolationException("duplicate (user, stream)"));

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID),
                    StreamErrorCode.CO_HOST_CONFLICT);

            assertThat(TxSyncSupport.registeredCount()).isZero();
        }

        @Test
        @DisplayName("[공격] MySQL에서 업그레이드 요청 INSERT와 데드락으로 끝나도 500이 아니라 CO_HOST_CONFLICT로 응답한다")
        void deadlockWithConcurrentUpgradeRequestMapsToConflict() {
            givenOpenStreamWithCandidates();
            when(streamMemberRepository.findWithStreamByLiveIdAndUserId(LIVE_ID, INVITEE_ID))
                    .thenReturn(Optional.empty());
            when(userPort.findAllByIds(Set.of(INVITEE_ID))).thenReturn(List.of(StreamFixtures.bandUser(INVITEE_ID)));
            when(streamMemberRepository.save(any(StreamMember.class)))
                    .thenThrow(new CannotAcquireLockException("Deadlock found when trying to get lock"));

            assertStreamError(() -> service.inviteCoHost(BROADCASTER_ID, LIVE_ID, INVITEE_ID),
                    StreamErrorCode.CO_HOST_CONFLICT);

            assertThat(TxSyncSupport.registeredCount()).isZero();
        }
    }

    /*
     * 11/19 BE 회의 알려진 문제 ① "초대 알림을 누르면 진행자 수락 없이 바로 입장" 서버 원인 점검.
     * enterRoom은 ACCEPTED 행만 진행자로 보므로, 수락 전(INVITED) 멤버는 송출(WHIP) 권한을 받지 못한다
     */
    @Nested
    @DisplayName("초대만 받은(INVITED) 멤버의 방 입장")
    class InvitedMemberEnterRoomTest {

        private AudioStream openStreamWithInvitedMember() {
            return StreamFixtures.streamWithCoHost(LIVE_ID, BROADCASTER_ID, BAND_ID, StreamStatus.OPEN, List.of(
                    StreamFixtures.member(901L, StreamFixtures.bandUser(BROADCASTER_ID), null, StreamMemberStatus.ACCEPTED),
                    StreamFixtures.member(MEMBER_ROW_ID, StreamFixtures.bandUser(INVITEE_ID), null, StreamMemberStatus.INVITED)
            ));
        }

        @Test
        @DisplayName("밴드 모드로 입장하면 진행자 목록(ACCEPTED)에 없어 FORBIDDEN이고 송출 path도 발급되지 않는다")
        void bandModeInvitedMemberForbidden() {
            when(audioStreamRepository.findById(LIVE_ID)).thenReturn(Optional.of(openStreamWithInvitedMember()));
            when(userPort.validAccessAboutStreamInBandMode(eq(INVITEE_ID), any())).thenReturn(false);

            assertStreamError(() -> service.enterRoom(INVITEE_ID, LIVE_ID), StreamErrorCode.FORBIDDEN_REQUEST);

            verify(userPort).validAccessAboutStreamInBandMode(eq(INVITEE_ID), coHostIdsCaptor.capture());
            assertThat(coHostIdsCaptor.getValue()).containsExactly(BROADCASTER_ID);
            verify(streamMemberRepository, never()).findWithStreamByLiveIdAndUserId(anyLong(), anyLong());
        }

        @Test
        @DisplayName("팬 모드로 입장하면 일반 청취자(HLS)로만 입장하고 WHIP 송출 URL을 받지 않는다")
        void fanModeInvitedMemberEntersAsListenerOnly() {
            when(audioStreamRepository.findById(LIVE_ID)).thenReturn(Optional.of(openStreamWithInvitedMember()));
            when(userPort.validAccessAboutStreamInBandMode(eq(INVITEE_ID), any())).thenReturn(true);
            when(userPort.isBandMode(INVITEE_ID)).thenReturn(false);
            when(userPort.getFanName(INVITEE_ID)).thenReturn("팬닉네임");
            when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
            when(zSetOperations.zCard("viewer:" + LIVE_ID)).thenReturn(1L);
            when(redisTemplate.hasKey("live:path-" + LIVE_ID)).thenReturn(true);
            when(bandMemberPort.getBandNameWithBandProfileByBroadcasterId(Set.of(BROADCASTER_ID))).thenReturn(List.of());

            StreamRoomResponse response = service.enterRoom(INVITEE_ID, LIVE_ID);

            assertThat(response.playback().role()).isEqualTo("LISTENER");
            assertThat(response.playback().protocol()).isEqualTo("HLS");
            assertThat(response.coPublishers()).isNull();
            verify(streamMemberRepository, never()).findWithStreamByLiveIdAndUserId(anyLong(), anyLong());
        }
    }
}
