package com.umc.bscene.global.util;

import com.umc.bscene.global.exception.BaseException;
import com.umc.bscene.global.response.code.GeneralErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * 짧은 시간 중복 등록 차단 (버튼 연타·네트워크 재전송 대비).
 * 같은 사용자가 같은 내용으로 WINDOW 안에 다시 등록하면 409로 막는다.
 * 컨트롤러에서 서비스 호출을 감싸므로 판단 시점에는 트랜잭션이 이미 커밋 또는 롤백된 상태다.
 * - 등록이 실패하면 표시를 지워 바로 다시 시도할 수 있게 한다
 * - Redis 장애 시에는 막지 않고 그대로 등록한다 (중복 방지보다 등록 가능이 우선)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DuplicateSubmissionGuard {

    static final Duration WINDOW = Duration.ofSeconds(10);
    private static final String KEY_PREFIX = "dup-submit:";

    private final StringRedisTemplate redisTemplate;

    // content: 같은 요청인지 가를 값 (밴드 id·요청 본문 등). toString이 내용을 그대로 담는 값(record, List)을 넘긴다
    public <T> T execute(String action, Long userId, Object content, Supplier<T> task) {
        String key = KEY_PREFIX + action + ":" + userId + ":" + sha256(String.valueOf(content));

        Boolean acquired;
        try {
            acquired = redisTemplate.opsForValue().setIfAbsent(key, "1", WINDOW);
        } catch (DataAccessException e) {
            log.warn("[DUPLICATE-GUARD] Redis를 사용할 수 없어 중복 확인 없이 진행합니다: action={}", action, e);
            return task.get();
        }
        if (!Boolean.TRUE.equals(acquired)) {
            throw new BaseException(GeneralErrorCode.DUPLICATE_REQUEST);
        }

        try {
            return task.get();
        } catch (RuntimeException e) {
            release(key);
            throw e;
        }
    }

    private void release(String key) {
        try {
            redisTemplate.delete(key);
        } catch (DataAccessException e) {
            log.warn("[DUPLICATE-GUARD] 실패한 요청의 중복 표시를 지우지 못했습니다 (최대 {}초 뒤 자동 만료)", WINDOW.toSeconds(), e);
        }
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
