package com.umc.bscene.domain.chat.websocket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.enums.BandMemberStatus;
import com.umc.bscene.domain.band.repository.BandMemberRepository;
import com.umc.bscene.domain.band.repository.BandRepository;
import com.umc.bscene.domain.stream.entity.AudioStream;
import com.umc.bscene.domain.stream.repository.AudioStreamRepository;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.UserMode;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.domain.user.repository.UserBlockRepository;
import com.umc.bscene.domain.user.repository.FanProfileRepository;
import com.umc.bscene.domain.user.entity.FanProfile;
import com.umc.bscene.domain.stream.repository.ReportHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class LiveChatWebSocketHandlerTest {
    private static final Long USER_ID = 1L;
    private static final Long LIVE_ID = 10L;
    private static final String SESSION_ID = "live-session-1";

    @Mock LiveChatWebSocketSessionRegistry sessionRegistry;
    @Mock UserRepository userRepository;
    @Mock UserBlockRepository userBlockRepository;
    @Mock ReportHistoryRepository reportHistoryRepository;
    @Mock FanProfileRepository fanProfileRepository;
    @Mock AudioStreamRepository audioStreamRepository;
    @Mock BandRepository bandRepository;
    @Mock BandMemberRepository bandMemberRepository;
    @Mock com.umc.bscene.domain.chat.moderation.ChatModerationService moderationService;
    @Mock WebSocketSession session;
    @Mock User user;
    @Mock FanProfile fanProfile;
    @Mock AudioStream live;
    @Mock Band band;

    private LiveChatWebSocketHandler handler;
    private ObjectMapper objectMapper;

    @Test
    void moderationFailureIsOnlySentToOriginatingSessionAndNeverBroadcast() throws Exception {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        org.mockito.Mockito.doThrow(new com.umc.bscene.domain.chat.moderation.ChatModerationException(
                com.umc.bscene.domain.chat.enums.code.error.ChatErrorCode.MESSAGE_RATE_LIMITED, 600L))
                .when(moderationService).check(
                        com.umc.bscene.domain.chat.moderation.ChatModerationService.Channel.LIVE,
                        LIVE_ID, USER_ID, "message");
        sendMessage();
        JsonNode error = captureSessionFrame();
        assertEquals("CHAT429_1", error.get("data").get("code").asText());
        assertEquals(600, error.get("data").get("retryAfterSeconds").asInt());
        org.mockito.Mockito.verify(sessionRegistry, org.mockito.Mockito.never())
                .broadcastExcept(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verifyNoInteractions(userBlockRepository, reportHistoryRepository);
    }

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        handler = new LiveChatWebSocketHandler(
                sessionRegistry, userRepository, userBlockRepository,
                reportHistoryRepository, fanProfileRepository, audioStreamRepository,
                bandRepository, bandMemberRepository, moderationService);
        when(session.getAttributes()).thenReturn(Map.of(
                LiveChatWebSocketHandshakeInterceptor.USER_ID_ATTRIBUTE, USER_ID,
                LiveChatWebSocketHandshakeInterceptor.LIVE_ID_ATTRIBUTE, LIVE_ID));
        lenient().when(session.getId()).thenReturn(SESSION_ID);
    }

    @Test
    void registersRoomSessionAndSendsConnectedEvent() throws Exception {
        handler.afterConnectionEstablished(session);

        verify(sessionRegistry).register(LIVE_ID, USER_ID, session);
        JsonNode frame = captureSessionFrame();
        assertEquals("system.event", frame.get("type").asText());
        assertEquals("connected", frame.get("data").get("event").asText());
    }

    @Test
    void broadcastsMessageToLiveRoom() throws Exception {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(fanProfileRepository.findByUser(user)).thenReturn(Optional.of(fanProfile));
        when(fanProfile.getNickname()).thenReturn("웨이비팬");
        when(userBlockRepository.findBlockedUserIdsRelatedTo(LIVE_ID, USER_ID))
                .thenReturn(Set.of(2L));
        when(reportHistoryRepository.findReporterIdsByLiveIdAndTargetUserId(LIVE_ID, USER_ID))
                .thenReturn(Set.of(3L));

        handler.handleTextMessage(session, new TextMessage("""
                {"type":"live-chat.send","data":{"content":"라이브 자주 해주세요!"},
                 "clientMsgId":"550e8400-e29b-41d4-a716-446655440000"}
                """));

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(sessionRegistry).broadcastExcept(eq(LIVE_ID), eq(Set.of(2L, 3L)), captor.capture());
        JsonNode frame = objectMapper.readTree(captor.getValue().getPayload());
        assertEquals("live-chat.message", frame.get("type").asText());
        assertEquals("웨이비팬", frame.get("data").get("senderName").asText());
        assertEquals(true, frame.get("data").get("senderProfileImageUrl").isNull());
        assertEquals("라이브 자주 해주세요!", frame.get("data").get("content").asText());
    }

    @Test
    void usesLiveBandProfileImageForAcceptedMemberInBandMode() throws Exception {
        stubMessageSender(UserMode.BAND);
        when(user.getId()).thenReturn(USER_ID);
        when(audioStreamRepository.findById(LIVE_ID)).thenReturn(Optional.of(live));
        when(live.getBroadcasterId()).thenReturn(99L);
        when(live.getBandId()).thenReturn(20L);
        when(bandMemberRepository.existsByBand_IdAndUser_IdAndStatus(
                20L, USER_ID, BandMemberStatus.ACCEPTED)).thenReturn(true);
        when(bandMemberRepository.findNicknameByBandIdAndUserIdAndStatus(
                20L, USER_ID, BandMemberStatus.ACCEPTED)).thenReturn(Optional.of("밴드활동명"));
        when(bandRepository.findById(20L)).thenReturn(Optional.of(band));
        when(band.getProfileImageUrl()).thenReturn("https://cdn.test/band.jpg");

        sendMessage();

        JsonNode frame = captureBroadcastFrame();
        assertEquals("밴드활동명", frame.get("data").get("senderName").asText());
        assertEquals("https://cdn.test/band.jpg",
                frame.get("data").get("senderProfileImageUrl").asText());
    }

    @Test
    void usesFanProfileImageInFanMode() throws Exception {
        stubMessageSender(UserMode.FAN);

        sendMessage();

        assertEquals("https://cdn.test/fan.jpg",
                captureBroadcastFrame().get("data").get("senderProfileImageUrl").asText());
    }

    @Test
    void rejectsBlankContent() throws Exception {
        handler.handleTextMessage(session, new TextMessage("""
                {"type":"live-chat.send","data":{"content":"  "},
                 "clientMsgId":"550e8400-e29b-41d4-a716-446655440000"}
                """));

        JsonNode frame = captureSessionFrame();
        assertEquals("system.error", frame.get("type").asText());
        assertEquals("LIVE400_6", frame.get("data").get("code").asText());
    }

    @Test
    void respondsWithPongToPing() throws Exception {
        handler.handleTextMessage(session, new TextMessage("""
                {"type":"ping","data":{}}
                """));

        JsonNode frame = captureSessionFrame();
        assertEquals("pong", frame.get("type").asText());
    }

    @Test
    void rejectsMalformedJson() throws Exception {
        handler.handleTextMessage(session, new TextMessage("{invalid-json"));

        JsonNode frame = captureSessionFrame();
        assertEquals("system.error", frame.get("type").asText());
        assertEquals("LIVE400_5", frame.get("data").get("code").asText());
    }

    @Test
    void rejectsUnsupportedFrameType() throws Exception {
        handler.handleTextMessage(session, new TextMessage("""
                {"type":"unknown","data":{}}
                """));

        JsonNode frame = captureSessionFrame();
        assertEquals("system.error", frame.get("type").asText());
        assertEquals("LIVE400_8", frame.get("data").get("code").asText());
    }

    @Test
    void unregistersSessionAfterConnectionClosed() {
        handler.afterConnectionClosed(session, CloseStatus.NORMAL);

        verify(sessionRegistry).unregister(LIVE_ID, SESSION_ID);
    }

    private JsonNode captureSessionFrame() throws Exception {
        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(sessionRegistry).sendToSession(eq(LIVE_ID), eq(SESSION_ID), captor.capture());
        return objectMapper.readTree(captor.getValue().getPayload());
    }

    private void stubMessageSender(UserMode mode) {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(user.getCurrentMode()).thenReturn(mode);
        when(fanProfileRepository.findByUser(user)).thenReturn(Optional.of(fanProfile));
        when(fanProfile.getNickname()).thenReturn("sender");
        when(fanProfile.getProfileImageUrl()).thenReturn("https://cdn.test/fan.jpg");
        when(userBlockRepository.findBlockedUserIdsRelatedTo(LIVE_ID, USER_ID))
                .thenReturn(Set.of());
        when(reportHistoryRepository.findReporterIdsByLiveIdAndTargetUserId(LIVE_ID, USER_ID))
                .thenReturn(Set.of());
    }

    private void sendMessage() {
        handler.handleTextMessage(session, new TextMessage("""
                {"type":"live-chat.send","data":{"content":"message"},
                 "clientMsgId":"550e8400-e29b-41d4-a716-446655440000"}
                """));
    }

    private JsonNode captureBroadcastFrame() throws Exception {
        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(sessionRegistry).broadcastExcept(eq(LIVE_ID), eq(Set.of()), captor.capture());
        return objectMapper.readTree(captor.getValue().getPayload());
    }
}
