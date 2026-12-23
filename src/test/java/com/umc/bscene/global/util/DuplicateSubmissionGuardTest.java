package com.umc.bscene.global.util;

import com.umc.bscene.global.exception.BaseException;
import com.umc.bscene.global.response.code.GeneralErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class DuplicateSubmissionGuardTest {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final DuplicateSubmissionGuard guard = new DuplicateSubmissionGuard(redisTemplate);
    private final AtomicInteger calls = new AtomicInteger();

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(values);
    }

    @Test
    @DisplayName("처음 요청은 10초짜리 표시를 남기고 실행한다")
    void firstRequestRuns() {
        when(values.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(10)))).thenReturn(true);

        String result = guard.execute("post", 1L, List.of(10L, "제목"), () -> "created");

        assertThat(result).isEqualTo("created");
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    @DisplayName("같은 내용이 표시가 남아 있는 동안 다시 오면 실행하지 않고 409")
    void duplicateIsRejected() {
        when(values.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(10)))).thenReturn(false);

        assertThatThrownBy(() -> guard.execute("post", 1L, List.of(10L, "제목"), calls::incrementAndGet))
                .isInstanceOf(BaseException.class)
                .extracting(e -> ((BaseException) e).getBaseResponseCode())
                .isEqualTo(GeneralErrorCode.DUPLICATE_REQUEST);
        assertThat(calls).hasValue(0);
    }

    @Test
    @DisplayName("사용자·종류·내용이 같아야 같은 요청으로 본다")
    void keyDependsOnUserActionAndContent() {
        when(values.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(10)))).thenReturn(true);

        guard.execute("post", 1L, List.of(10L, "제목"), () -> null);
        guard.execute("post", 1L, List.of(10L, "제목"), () -> null);
        guard.execute("post", 2L, List.of(10L, "제목"), () -> null);
        guard.execute("post", 1L, List.of(10L, "다른 제목"), () -> null);
        guard.execute("performance", 1L, List.of(10L, "제목"), () -> null);

        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
        verify(values, times(5)).setIfAbsent(keys.capture(), eq("1"), eq(Duration.ofSeconds(10)));
        assertThat(keys.getAllValues().get(0)).isEqualTo(keys.getAllValues().get(1));
        assertThat(keys.getAllValues().subList(1, 5)).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("등록이 실패하면 표시를 지워 바로 다시 시도할 수 있게 한다")
    void failureReleasesKey() {
        when(values.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(10)))).thenReturn(true);

        assertThatThrownBy(() -> guard.execute("post", 1L, "c", () -> {
            throw new IllegalStateException("validation failed");
        })).isInstanceOf(IllegalStateException.class);

        verify(redisTemplate).delete(anyString());
    }

    @Test
    @DisplayName("Redis를 쓸 수 없으면 막지 않고 그대로 등록한다")
    void redisDownFailsOpen() {
        when(values.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(10))))
                .thenThrow(new RedisConnectionFailureException("down"));

        assertThat(guard.execute("post", 1L, "c", () -> "created")).isEqualTo("created");
    }
}
