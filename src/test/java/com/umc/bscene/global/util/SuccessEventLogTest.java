package com.umc.bscene.global.util;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SuccessEventLogTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(SuccessEventLog.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final TransactionTemplate tx = new TransactionTemplate(new NoResourceTransactionManager());

    @BeforeEach
    void setUp() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
    }

    @Test
    @DisplayName("가입이 커밋되면 커밋 이후에 식별자만 담은 로그를 남긴다")
    void logsSignupCompletedAfterCommit() {
        tx.executeWithoutResult(status -> {
            SuccessEventLog.signupCompleted(1L, "KAKAO");
            assertThat(appender.list).isEmpty();
        });

        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.get(0).getFormattedMessage())
                .isEqualTo("[EVENT] name=signup_completed userId=1 provider=KAKAO");
    }

    @Test
    @DisplayName("공연 관심 등록이 커밋되면 등록 경로를 구분해 로그를 남긴다")
    void logsConcertInterestAddedWithSource() {
        tx.executeWithoutResult(status ->
                SuccessEventLog.concertInterestAdded(1L, 10L, SuccessEventLog.InterestSource.DIRECT));
        tx.executeWithoutResult(status ->
                SuccessEventLog.concertInterestAdded(1L, 11L, SuccessEventLog.InterestSource.ALARM));

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage).containsExactly(
                "[EVENT] name=concert_interest_added userId=1 performanceId=10 source=DIRECT",
                "[EVENT] name=concert_interest_added userId=1 performanceId=11 source=ALARM");
    }

    @Test
    @DisplayName("예외로 롤백되면 로그를 남기지 않는다")
    void noLogOnRollbackByException() {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            SuccessEventLog.signupCompleted(1L, "APPLE");
            throw new IllegalStateException("fail after save");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(appender.list).isEmpty();
    }

    @Test
    @DisplayName("rollback-only로 끝나도 로그를 남기지 않는다")
    void noLogOnRollbackOnly() {
        tx.executeWithoutResult(status -> {
            SuccessEventLog.concertInterestAdded(1L, 10L, SuccessEventLog.InterestSource.DIRECT);
            status.setRollbackOnly();
        });

        assertThat(appender.list).isEmpty();
    }

    @Test
    @DisplayName("트랜잭션 밖에서 호출되면 바로 로그를 남긴다")
    void logsImmediatelyWithoutTransaction() {
        SuccessEventLog.signupCompleted(1L, "KAKAO");

        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.get(0).getFormattedMessage())
                .isEqualTo("[EVENT] name=signup_completed userId=1 provider=KAKAO");
    }

    // 실제 리소스 없이 Spring의 커밋/롤백 동기화 흐름만 그대로 돌리는 트랜잭션 매니저
    private static class NoResourceTransactionManager extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
