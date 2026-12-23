package com.umc.bscene.domain.chat.moderation;

import com.umc.bscene.domain.chat.enums.code.error.ChatErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.*;

/** Opt-in against a disposable LOCAL Redis, never an application/production Redis. */
@EnabledIfEnvironmentVariable(named = "CHAT_MODERATION_REDIS_TEST_PORT", matches = "[0-9]+")
class ChatModerationRedisIntegrationTest {
    LettuceConnectionFactory factory;
    StringRedisTemplate redis;
    ChatModerationService service;
    long roomId;
    String key;

    @BeforeEach void setup() {
        factory = new LettuceConnectionFactory("127.0.0.1", Integer.parseInt(System.getenv("CHAT_MODERATION_REDIS_TEST_PORT")));
        factory.afterPropertiesSet();
        factory.start();
        redis = new StringRedisTemplate(factory);
        service = new ChatModerationService(redis, new ChatContentFilter());
        roomId = UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE;
        key = "chat:moderation:live:" + roomId + ":1";
    }

    @AfterEach void cleanup() {
        if (redis != null) redis.delete(key);
        if (factory != null) factory.destroy();
    }

    void send(String text) { service.check(ChatModerationService.Channel.LIVE, roomId, 1L, text); }

    // Seed ages atomically relative to Redis TIME, avoiding sleeps and local clock drift.
    void seed(String body) {
        String script = "local t=redis.call('TIME'); local now=tonumber(t[1])*1000+math.floor(tonumber(t[2])/1000); " + body;
        redis.execute(new DefaultRedisScript<>(script, Long.class), List.of(key));
    }

    @Test void rateViolationMutesAndReconnectDoesNotClearOrExtendMute() {
        send("hello");
        assertThatThrownBy(() -> send("different")).extracting("baseResponseCode")
                .isEqualTo(ChatErrorCode.MESSAGE_RATE_LIMITED);
        Object until = redis.opsForHash().get(key, "mutedUntil");
        var reconnected = new ChatModerationService(redis, new ChatContentFilter());
        assertThatThrownBy(() -> reconnected.check(ChatModerationService.Channel.LIVE, roomId, 1L, "hello"))
                .extracting("baseResponseCode").isEqualTo(ChatErrorCode.CHAT_TEMPORARILY_MUTED);
        assertThat(redis.opsForHash().get(key, "mutedUntil")).isEqualTo(until);
        assertThat(redis.getExpire(key)).isBetween(598L, 600L);
    }

    @Test void slidingWindowRejectsSixthButNotExpiredEntries() {
        seed("for i=1,5 do redis.call('HSET',KEYS[1],'r'..i,now-(i+1)*1000) end; return 1");
        assertThatThrownBy(() -> send("hello")).extracting("baseResponseCode").isEqualTo(ChatErrorCode.MESSAGE_RATE_LIMITED);
        redis.delete(key);
        seed("for i=1,5 do redis.call('HSET',KEYS[1],'r'..i,now-10000) end; return 1");
        assertThatCode(() -> send("hello")).doesNotThrowAnyException();
    }

    @Test void duplicateChecksLastThreeAndExemptsShortMessages() {
        seed("redis.call('HSET',KEYS[1],'t3',now-29000,'c3','hello'); return 1");
        assertThatThrownBy(() -> send("H E L L O!")).extracting("baseResponseCode").isEqualTo(ChatErrorCode.MESSAGE_REPEATED);
        redis.delete(key);
        seed("redis.call('HSET',KEYS[1],'t1',now-2000,'c1','ㅋㅋ'); return 1");
        assertThatCode(() -> send("ㅋㅋ")).doesNotThrowAnyException();
        redis.delete(key);
        seed("redis.call('HSET',KEYS[1],'t1',now-30000,'c1','hello'); return 1");
        assertThatCode(() -> send("hello")).doesNotThrowAnyException();
    }

    @Test void contentViolationAndExpiredMuteAndUserIsolation() {
        assertThatThrownBy(() -> send("example.com")).extracting("baseResponseCode").isEqualTo(ChatErrorCode.MESSAGE_LINK_BLOCKED);
        assertThatCode(() -> service.check(ChatModerationService.Channel.LIVE, roomId, 2L, "hello")).doesNotThrowAnyException();
        redis.delete("chat:moderation:live:" + roomId + ":2");
        seed("redis.call('HSET',KEYS[1],'mutedUntil',now-1,'last',now-600000); return 1");
        assertThatCode(() -> send("hello")).doesNotThrowAnyException();
    }

    @Test void concurrentConnectionsAllowOnlyOneMessage() throws Exception {
        try (var pool = Executors.newFixedThreadPool(8)) {
            var calls = new ArrayList<java.util.concurrent.Callable<Boolean>>();
            for (int i = 0; i < 8; i++) calls.add(() -> {
                try { send("hello"); return true; }
                catch (ChatModerationException rejected) { return false; }
            });
            long accepted = 0;
            for (var future : pool.invokeAll(calls)) if (future.get()) accepted++;
            assertThat(accepted).isEqualTo(1);
        }
    }
}
