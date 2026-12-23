package com.umc.bscene.domain.chat.moderation;

import com.umc.bscene.domain.chat.enums.code.error.ChatErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"unchecked", "rawtypes"})
class ChatModerationServiceTest {
    @Mock StringRedisTemplate redis;
    ChatModerationService service;

    @BeforeEach void setup() { service = new ChatModerationService(redis, new ChatContentFilter()); }

    @ParameterizedTest
    @CsvSource({"1,MESSAGE_RATE_LIMITED", "2,MESSAGE_REPEATED", "3,MESSAGE_LINK_BLOCKED",
            "4,MESSAGE_PROFANITY_BLOCKED", "5,CHAT_TEMPORARILY_MUTED"})
    void mapsAtomicRejectionsAndRoundsRemainingTimeUp(int reason, ChatErrorCode code) {
        when(redis.execute(any(DefaultRedisScript.class), anyList(), anyString(), anyString(), anyString()))
                .thenReturn(List.of((long) reason, 599001L));
        assertThatThrownBy(() -> service.check(ChatModerationService.Channel.LIVE, 10L, 1L, "hello"))
                .isInstanceOf(ChatModerationException.class)
                .extracting("baseResponseCode", "retryAfterSeconds").containsExactly(code, 600L);
    }

    @Test void isolatesChannelRoomAndUserAndClassifiesBeforeRedis() {
        when(redis.execute(any(DefaultRedisScript.class), anyList(), anyString(), anyString(), anyString()))
                .thenReturn(List.of(0L, 0L));
        service.check(ChatModerationService.Channel.LIVE, 10L, 1L, "씨.발");
        service.check(ChatModerationService.Channel.DM, 10L, 1L, "https://example.com");
        verify(redis).execute(any(DefaultRedisScript.class), eq(List.of("chat:moderation:live:10:1")),
                anyString(), anyString(), eq("4"));
        verify(redis).execute(any(DefaultRedisScript.class), eq(List.of("chat:moderation:dm:10:1")),
                anyString(), anyString(), eq("3"));
    }

    @Test void failsClosedIfRedisIsUnavailable() {
        when(redis.execute(any(DefaultRedisScript.class), anyList(), anyString(), anyString(), anyString()))
                .thenThrow(new RedisConnectionFailureException("offline"));
        assertThatThrownBy(() -> service.check(ChatModerationService.Channel.DM, 1L, 2L, "hello"))
                .extracting("baseResponseCode").isEqualTo(ChatErrorCode.MODERATION_UNAVAILABLE);
    }

    @Test void failsClosedOnMissingResult() {
        assertThatThrownBy(() -> service.check(ChatModerationService.Channel.DM, 1L, 2L, "hello"))
                .extracting("baseResponseCode").isEqualTo(ChatErrorCode.MODERATION_UNAVAILABLE);
    }
}
