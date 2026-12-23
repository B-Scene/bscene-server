package com.umc.bscene.domain.chat.service;

import com.umc.bscene.domain.chat.dto.request.ChatMessageSendRequest;
import com.umc.bscene.domain.chat.entity.ChatRoom;
import com.umc.bscene.domain.chat.enums.ChatContextType;
import com.umc.bscene.domain.chat.enums.code.error.ChatErrorCode;
import com.umc.bscene.domain.chat.port.NotifyPort;
import com.umc.bscene.domain.chat.repository.ChatMessageRepository;
import com.umc.bscene.domain.chat.repository.ChatRoomRepository;
import com.umc.bscene.domain.session.repository.SessionApplicationSubmissionRepository;
import com.umc.bscene.domain.session.repository.SessionBasicProfileRepository;
import com.umc.bscene.support.StreamFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ChatMessageServiceTest {
    ChatRoomRepository rooms = mock(ChatRoomRepository.class);
    ChatMessageRepository messages = mock(ChatMessageRepository.class);
    SessionApplicationSubmissionRepository submissions = mock(SessionApplicationSubmissionRepository.class);
    SessionBasicProfileRepository profiles = mock(SessionBasicProfileRepository.class);
    NotifyPort notifications = mock(NotifyPort.class);
    ChatMessageService service = new ChatMessageService(rooms, messages, submissions, profiles, notifications);

    @Test void rejectsMoreThanTwoThousandCharacters() {
        assertThatThrownBy(() -> service.send(1L, new ChatMessageSendRequest(10L, "a".repeat(2001))))
                .extracting("baseResponseCode").isEqualTo(ChatErrorCode.DM_CONTENT_TOO_LONG);
        verifyNoInteractions(rooms, messages, notifications);
    }

    @Test void nonParticipantCannotSend() {
        when(rooms.findDetail(10L)).thenReturn(Optional.of(room()));
        assertThatThrownBy(() -> service.send(3L, new ChatMessageSendRequest(10L, "hello")))
                .extracting("baseResponseCode").isEqualTo(ChatErrorCode.CHAT_ROOM_ACCESS_DENIED);
        verifyNoInteractions(messages, profiles, notifications);
    }

    @Test void acceptsTwoThousandCharacters() {
        assertSavesRepeatedly("a".repeat(2000));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://example.com/video", "씨발", "같은 메시지 반복"})
    void directMessagesDoNotApplyLiveChatContentOrRateRules(String content) {
        assertSavesRepeatedly(content);
    }

    private void assertSavesRepeatedly(String content) {
        when(rooms.findDetail(10L)).thenReturn(Optional.of(room()));
        when(messages.saveAndFlush(any())).thenAnswer(call -> {
            var message = call.getArgument(0);
            ReflectionTestUtils.setField(message, "chatMessageId", 20L);
            ReflectionTestUtils.setField(message, "createdAt", java.time.LocalDateTime.now());
            return message;
        });
        TransactionSynchronizationManager.initSynchronization();
        try {
            for (int i = 0; i < 6; i++) {
                assertThat(service.send(1L, new ChatMessageSendRequest(10L, content)).message().content()).isEqualTo(content);
            }
            verify(messages, times(6)).saveAndFlush(any());
            verifyNoInteractions(notifications);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private ChatRoom room() {
        var room = ChatRoom.builder().contextType(ChatContextType.SESSION_SEARCH)
                .sender(StreamFixtures.fanUser(1L)).recipient(StreamFixtures.fanUser(2L)).build();
        ReflectionTestUtils.setField(room, "chatRoomId", 10L);
        return room;
    }
}
