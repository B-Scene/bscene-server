package com.umc.bscene.global.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 사용자 행동 성공 이벤트 로그. 요청이 들어온 시점이 아니라 DB 커밋이 끝난 뒤에만 남겨,
 * 검증 실패·중복 요청처럼 롤백된 요청은 기록되지 않는다.
 * 개인정보(이름·이메일 등)는 남기지 않고 식별자만 기록한다. 생성 성공 로그({@link CreationLog})와 같은 원칙이다.
 */
@Slf4j
public final class SuccessEventLog {

    // 공연 관심이 등록된 경로. 사용자가 직접 누른 것과 알림 설정에 딸려 등록된 것을 집계에서 나눠 볼 수 있게 한다
    public enum InterestSource {
        DIRECT, // 관심 등록 API 를 직접 호출
        ALARM   // 공연 알림을 켜면서 함께 등록
    }

    private SuccessEventLog() {
    }

    // 소셜 가입 완료. provider 는 가입에 쓴 소셜 제공자 이름(KAKAO, APPLE)
    public static void signupCompleted(Long userId, String provider) {
        afterCommit(() -> log.info("[EVENT] name=signup_completed userId={} provider={}", userId, provider));
    }

    // 공연 관심 등록. 해제 후 다시 등록해도 등록할 때마다 남긴다 (한 번만 셀지는 집계 쪽에서 정한다)
    public static void concertInterestAdded(Long userId, Long performanceId, InterestSource source) {
        afterCommit(() -> log.info("[EVENT] name=concert_interest_added userId={} performanceId={} source={}",
                userId, performanceId, source));
    }

    private static void afterCommit(Runnable write) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            write.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                write.run();
            }
        });
    }
}
