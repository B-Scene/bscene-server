package com.umc.bscene.domain.chat.service;

import com.umc.bscene.domain.chat.dto.request.ChatMessageSendRequest;
import com.umc.bscene.domain.chat.entity.ChatRoom;
import com.umc.bscene.domain.chat.enums.ChatContextType;
import com.umc.bscene.domain.chat.enums.code.error.ChatErrorCode;
import com.umc.bscene.domain.chat.moderation.ChatModerationException;
import com.umc.bscene.domain.chat.moderation.ChatModerationService;
import com.umc.bscene.domain.chat.port.NotifyPort;
import com.umc.bscene.domain.chat.repository.ChatMessageRepository;
import com.umc.bscene.domain.chat.repository.ChatRoomRepository;
import com.umc.bscene.domain.session.repository.SessionApplicationSubmissionRepository;
import com.umc.bscene.domain.session.repository.SessionBasicProfileRepository;
import com.umc.bscene.support.StreamFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ChatMessageModerationTest {
    ChatRoomRepository rooms = mock(ChatRoomRepository.class);
    ChatMessageRepository messages = mock(ChatMessageRepository.class);
    SessionApplicationSubmissionRepository submissions = mock(SessionApplicationSubmissionRepository.class);
    SessionBasicProfileRepository profiles = mock(SessionBasicProfileRepository.class);
    NotifyPort notifications = mock(NotifyPort.class);
    ChatModerationService moderation = mock(ChatModerationService.class);
    ChatMessageService service = new ChatMessageService(rooms, messages, submissions, profiles, notifications, moderation);

    @Test void rejectionDoesNotSaveNotifyOrRejoinRecipient() {
        ChatRoom room = ChatRoom.builder().contextType(ChatContextType.SESSION_SEARCH)
                .sender(StreamFixtures.fanUser(1L)).recipient(StreamFixtures.fanUser(2L)).build();
        ReflectionTestUtils.setField(room, "chatRoomId", 10L);
        room.leave(2L);
        when(rooms.findDetail(10L)).thenReturn(Optional.of(room));
        doThrow(new ChatModerationException(ChatErrorCode.MESSAGE_LINK_BLOCKED, 600L))
                .when(moderation).check(ChatModerationService.Channel.DM, 10L, 1L, "example.com");
        assertThatThrownBy(() -> service.send(1L, new ChatMessageSendRequest(10L, "example.com")))
                .isInstanceOf(ChatModerationException.class);
        assertThat(room.hasLeft(2L)).isTrue();
        verifyNoInteractions(messages, profiles, notifications);
    }

    @Test void oversizedMessageIsRejectedBeforeModerationOrDatabaseAccess() {
        assertThatThrownBy(() -> service.send(1L, new ChatMessageSendRequest(10L, "a".repeat(501))))
                .extracting("baseResponseCode").isEqualTo(ChatErrorCode.DM_CONTENT_TOO_LONG);
        verifyNoInteractions(rooms, messages, moderation, notifications);
    }

    @Test void nonParticipantCannotConsumeAnotherUsersModerationState() {
        ChatRoom room = ChatRoom.builder().contextType(ChatContextType.SESSION_SEARCH)
                .sender(StreamFixtures.fanUser(1L)).recipient(StreamFixtures.fanUser(2L)).build();
        when(rooms.findDetail(10L)).thenReturn(Optional.of(room));
        assertThatThrownBy(() -> service.send(3L, new ChatMessageSendRequest(10L, "hello")))
                .extracting("baseResponseCode").isEqualTo(ChatErrorCode.CHAT_ROOM_ACCESS_DENIED);
        verifyNoInteractions(moderation, messages, profiles, notifications);
    }

    @Test void validFiveHundredCharacterMessageIsSavedAndNotificationWaitsForCommit() {
        ChatRoom room = ChatRoom.builder().contextType(ChatContextType.SESSION_SEARCH)
                .sender(StreamFixtures.fanUser(1L)).recipient(StreamFixtures.fanUser(2L)).build();
        ReflectionTestUtils.setField(room, "chatRoomId", 10L);
        when(rooms.findDetail(10L)).thenReturn(Optional.of(room));
        when(messages.saveAndFlush(any())).thenAnswer(call -> {
            var message = call.getArgument(0);
            ReflectionTestUtils.setField(message, "chatMessageId", 20L);
            ReflectionTestUtils.setField(message, "createdAt", java.time.LocalDateTime.now());
            return message;
        });
        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
        try {
            var result = service.send(1L, new ChatMessageSendRequest(10L, "a".repeat(500)));
            assertThat(result.message().content()).hasSize(500);
            var order = inOrder(moderation, messages);
            order.verify(moderation).check(ChatModerationService.Channel.DM, 10L, 1L, "a".repeat(500));
            order.verify(messages).saveAndFlush(any());
            verifyNoInteractions(notifications);
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
