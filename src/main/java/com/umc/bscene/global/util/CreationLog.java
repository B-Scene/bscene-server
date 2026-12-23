package com.umc.bscene.global.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 생성 성공 로그. 버튼 탭이 아니라 DB 커밋이 끝난 뒤에만 남겨, 롤백된 요청은 기록되지 않는다.
 * 개인정보·본문은 남기지 않고 식별자(사용자·대상·밴드 id)만 기록한다.
 */
@Slf4j
public final class CreationLog {

    public enum Target {
        BAND, SESSION_RECRUITMENT, POST, PERFORMANCE
    }

    private CreationLog() {
    }

    public static void afterCommit(Target target, Long userId, Long targetId, Long bandId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            write(target, userId, targetId, bandId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                write(target, userId, targetId, bandId);
            }
        });
    }

    private static void write(Target target, Long userId, Long targetId, Long bandId) {
        log.info("[CREATE] target={} userId={} targetId={} bandId={}", target, userId, targetId, bandId);
    }
}
