package db.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assertions.assertThrows;

// V63: report_history 중복 정리 후 (라이브, 신고자, 대상) unique 제약 추가
class ReportHistoryMigrationTest {

    @Test
    void 중복_신고는_가장_먼저_접수된_행만_남기고_unique_제약을_건다() throws Exception {
        String url = "jdbc:h2:mem:report-history-migration;MODE=MySQL;DB_CLOSE_DELAY=-1";
        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            createTable(statement);
            // (라이브 1, 신고자 10, 대상 20) 3건 중복, (라이브 1, 신고자 11, 대상 20)과 (라이브 2, 신고자 10, 대상 20)은 단건
            statement.execute("INSERT INTO report_history VALUES (1, 1, 10, 20, 'ABUSE')");
            statement.execute("INSERT INTO report_history VALUES (2, 1, 10, 20, 'SPAM')");
            statement.execute("INSERT INTO report_history VALUES (3, 1, 11, 20, 'ABUSE')");
            statement.execute("INSERT INTO report_history VALUES (4, 1, 10, 20, 'ETC')");
            statement.execute("INSERT INTO report_history VALUES (5, 2, 10, 20, 'ABUSE')");
        }

        migrateFromVersion62(url);

        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            assertThat(ids(statement)).containsExactly(1L, 3L, 5L);
            assertThrows(SQLException.class,
                    () -> statement.execute("INSERT INTO report_history VALUES (6, 1, 10, 20, 'SPAM')"));
            // 조합이 하나라도 다르면 저장된다
            statement.execute("INSERT INTO report_history VALUES (7, 1, 12, 20, 'SPAM')");
        }
    }

    @Test
    void 같은_이름의_unique_인덱스가_이미_있으면_건너뛴다() throws Exception {
        String url = "jdbc:h2:mem:report-history-migration-existing;MODE=MySQL;DB_CLOSE_DELAY=-1";
        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            createTable(statement);
            statement.execute("CREATE UNIQUE INDEX uk_report_history_live_reporter_target "
                    + "ON report_history (audio_stream_id, reporter_id, target_user_id)");
            statement.execute("INSERT INTO report_history VALUES (1, 1, 10, 20, 'ABUSE')");
        }

        assertThatCode(() -> migrateFromVersion62(url)).doesNotThrowAnyException();

        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            assertThat(ids(statement)).containsExactly(1L);
        }
    }

    private void createTable(Statement statement) throws SQLException {
        statement.execute("""
                CREATE TABLE report_history (
                    id BIGINT PRIMARY KEY,
                    audio_stream_id BIGINT NOT NULL,
                    reporter_id BIGINT NOT NULL,
                    target_user_id BIGINT NOT NULL,
                    report_type VARCHAR(20) NOT NULL
                )
                """);
    }

    private List<Long> ids(Statement statement) throws SQLException {
        List<Long> ids = new ArrayList<>();
        try (ResultSet rows = statement.executeQuery("SELECT id FROM report_history ORDER BY id")) {
            while (rows.next()) {
                ids.add(rows.getLong(1));
            }
        }
        return ids;
    }

    private void migrateFromVersion62(String url) {
        Flyway.configure()
                .dataSource(url, "sa", "")
                .baselineOnMigrate(true)
                .baselineVersion("62")
                .load()
                .migrate();
    }
}
