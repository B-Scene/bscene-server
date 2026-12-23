package db.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

class ReplayStatusMigrationTest {

    private static final String URL = "jdbc:h2:mem:replay-status-migration;MODE=MySQL;DB_CLOSE_DELAY=-1";

    @Test
    void addReplayStatusAndBackfillFromExistingReplays() throws Exception {
        try (Connection connection = DriverManager.getConnection(URL, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE audio_stream (
                        audio_stream_id BIGINT PRIMARY KEY,
                        replay_notification_sent_at TIMESTAMP
                    )
                    """);
            statement.execute("""
                    CREATE TABLE stream_replay (
                        stream_replay_id BIGINT PRIMARY KEY,
                        audio_stream_id BIGINT NOT NULL
                    )
                    """);
            // 1: 다시보기 행 있음(알림 전, 업로드 중일 수 있음) → READY (배포 전 노출 유지)
            // 2: 행 없음 + 등록 완료 알림 발송 → EXPIRED (보관 기간 만료로 삭제됨)
            // 3: 행·알림 모두 없음 → NONE
            // 4: 행 있음 + 알림 발송 → READY
            statement.execute("""
                    INSERT INTO audio_stream VALUES
                        (1, NULL),
                        (2, TIMESTAMP '2026-12-01 10:00:00'),
                        (3, NULL),
                        (4, TIMESTAMP '2026-12-01 10:00:00')
                    """);
            statement.execute("INSERT INTO stream_replay VALUES (10, 1), (11, 1), (12, 4)");
        }

        Flyway.configure()
                .dataSource(URL, "sa", "")
                .baselineOnMigrate(true)
                .baselineVersion("65")
                .load()
                .migrate();

        assertThat(replayStatusOf(1L)).isEqualTo("READY");
        assertThat(replayStatusOf(2L)).isEqualTo("EXPIRED");
        assertThat(replayStatusOf(3L)).isEqualTo("NONE");
        assertThat(replayStatusOf(4L)).isEqualTo("READY");

        // 마이그레이션 이후 새로 생기는 라이브는 기본값 NONE
        try (Connection connection = DriverManager.getConnection(URL, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO audio_stream (audio_stream_id) VALUES (5)");
        }
        assertThat(replayStatusOf(5L)).isEqualTo("NONE");
    }

    private String replayStatusOf(long audioStreamId) throws Exception {
        try (Connection connection = DriverManager.getConnection(URL, "sa", "");
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT \"replay_status\" FROM audio_stream WHERE audio_stream_id = ?")) {
            statement.setLong(1, audioStreamId);
            try (ResultSet row = statement.executeQuery()) {
                assertThat(row.next()).isTrue();
                return row.getString(1);
            }
        }
    }
}
