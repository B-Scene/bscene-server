package db.migration;

import db.migration.V61__rename_stream_unique_constraints.RenamePlan;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V61 stream unique 제약 이름 변경 마이그레이션 테스트.
 * <p>
 * RENAME INDEX·DROP INDEX 실행은 MySQL 전용이라, 무엇을 바꾸고 지울지 정하는 계획 로직과
 * 인덱스 메타데이터 읽기는 H2로 검증하고, H2에서는 아무것도 바꾸지 않는지 확인한다.
 */
@DisplayName("V61 stream unique 제약 이름 변경")
class StreamUniqueConstraintRenameMigrationTest {

    private static final String NEW_NAME = "uk_audio_stream_path";
    private static final List<String> PATH = List.of("path");

    private static Map<String, List<String>> indexes(Object... nameAndColumns) {
        Map<String, List<String>> indexes = new LinkedHashMap<>();
        for (int i = 0; i < nameAndColumns.length; i += 2) {
            @SuppressWarnings("unchecked")
            List<String> columns = (List<String>) nameAndColumns[i + 1];
            indexes.put((String) nameAndColumns[i], columns);
        }
        return indexes;
    }

    @Nested
    @DisplayName("plan: 이름 변경·중복 제거 계획")
    class Plan {

        @Test
        @DisplayName("운영: Hibernate 자동 이름만 있으면 새 이름으로 RENAME 한다")
        void renamesAutoNamedIndex() {
            RenamePlan plan = V61__rename_stream_unique_constraints.plan(
                    indexes("UKr5ycn0rqc2x8ckbyiv4rywnmn", PATH), PATH, NEW_NAME);

            assertThat(plan.alreadyNamed()).isFalse();
            assertThat(plan.renameFrom()).isEqualTo("UKr5ycn0rqc2x8ckbyiv4rywnmn");
            assertThat(plan.drops()).isEmpty();
        }

        @Test
        @DisplayName("dev: 새 이름과 옛 이름이 둘 다 있으면 옛 이름만 지운다")
        void dropsDuplicateWhenNewNameExists() {
            RenamePlan plan = V61__rename_stream_unique_constraints.plan(
                    indexes("UKr5ycn0rqc2x8ckbyiv4rywnmn", PATH, NEW_NAME, PATH), PATH, NEW_NAME);

            assertThat(plan.alreadyNamed()).isTrue();
            assertThat(plan.renameFrom()).isNull();
            assertThat(plan.drops()).containsExactly("UKr5ycn0rqc2x8ckbyiv4rywnmn");
        }

        @Test
        @DisplayName("이미 새 이름만 있으면 아무것도 하지 않는다 (재실행 멱등)")
        void skipsWhenAlreadyRenamed() {
            RenamePlan plan = V61__rename_stream_unique_constraints.plan(
                    indexes(NEW_NAME, PATH), PATH, NEW_NAME);

            assertThat(plan.alreadyNamed()).isTrue();
            assertThat(plan.renameFrom()).isNull();
            assertThat(plan.drops()).isEmpty();
        }

        @Test
        @DisplayName("같은 컬럼의 unique 인덱스가 없으면 새로 만들지 않고 건너뛴다")
        void skipsWhenNoUniqueIndex() {
            RenamePlan plan = V61__rename_stream_unique_constraints.plan(
                    indexes("UK_other", List.of("title")), PATH, NEW_NAME);

            assertThat(plan.alreadyNamed()).isFalse();
            assertThat(plan.renameFrom()).isNull();
            assertThat(plan.drops()).isEmpty();
        }

        @Test
        @DisplayName("옛 이름이 여러 개면 하나만 RENAME 하고 나머지는 지운다")
        void keepsOneOfManyDuplicates() {
            RenamePlan plan = V61__rename_stream_unique_constraints.plan(
                    indexes("UK_a", PATH, "UK_b", PATH, "UK_c", PATH), PATH, NEW_NAME);

            assertThat(plan.renameFrom()).isEqualTo("UK_a");
            assertThat(plan.drops()).containsExactly("UK_b", "UK_c");
        }

        @Test
        @DisplayName("컬럼 순서가 다른 복합 인덱스는 외래 키가 기댈 수 있어 건드리지 않는다")
        void ignoresDifferentColumnOrder() {
            List<String> streamUser = List.of("audio_stream_id", "user_id");
            RenamePlan plan = V61__rename_stream_unique_constraints.plan(
                    indexes("UK_reversed", List.of("user_id", "audio_stream_id"), "UK_same", streamUser),
                    streamUser,
                    "uk_live_alarm_stream_user");

            assertThat(plan.renameFrom()).isEqualTo("UK_same");
            assertThat(plan.drops()).isEmpty();
        }

        @Test
        @DisplayName("이름·컬럼 비교는 대소문자를 무시한다")
        void comparesIgnoringCase() {
            RenamePlan plan = V61__rename_stream_unique_constraints.plan(
                    indexes("UK_OLD", List.of("PATH"), "UK_AUDIO_STREAM_PATH", List.of("PATH")), PATH, NEW_NAME);

            assertThat(plan.renameFrom()).isNull();
            assertThat(plan.drops()).containsExactly("UK_OLD");
        }

        @Test
        @DisplayName("새 이름이 다른 컬럼에 이미 쓰이고 있으면 실패시킨다")
        void failsWhenNewNameUsedByOtherColumns() {
            assertThatThrownBy(() -> V61__rename_stream_unique_constraints.plan(
                    indexes(NEW_NAME, List.of("title"), "UK_old", PATH), PATH, NEW_NAME))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(NEW_NAME);
        }
    }

    @Test
    @DisplayName("대상 제약 이름은 엔티티 @UniqueConstraint 이름과 같다")
    void targetNamesMatchEntities() {
        assertThat(V61__rename_stream_unique_constraints.TARGETS)
                .extracting(V61__rename_stream_unique_constraints.Target::constraintName)
                .containsExactly(
                        "uk_audio_stream_path",
                        "uk_stream_member_path",
                        "uk_stream_replay_s3_key",
                        "uk_live_alarm_stream_user"
                );
    }

    @Test
    @DisplayName("uniqueIndexes: PK·일반 인덱스는 빼고 unique 인덱스의 컬럼을 인덱스 내 순서대로 읽는다")
    void readsUniqueIndexColumnsInIndexOrder() throws Exception {
        String url = "jdbc:h2:mem:v61-unique-indexes;MODE=MySQL;DB_CLOSE_DELAY=-1";
        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE live_alarm (
                        id BIGINT PRIMARY KEY,
                        audio_stream_id BIGINT NOT NULL,
                        user_id BIGINT NOT NULL,
                        reminder_sent_at TIMESTAMP
                    )
                    """);
            // 테이블 컬럼 순서와 반대로 만든 복합 unique: 인덱스 내 순서를 따라야 한다
            statement.execute("CREATE UNIQUE INDEX UK_user_stream ON live_alarm (user_id, audio_stream_id)");
            statement.execute("CREATE INDEX idx_reminder ON live_alarm (reminder_sent_at)");

            Map<String, List<String>> uniqueIndexes =
                    V61__rename_stream_unique_constraints.uniqueIndexes(connection, "LIVE_ALARM");

            assertThat(uniqueIndexes).hasSize(1);
            assertThat(uniqueIndexes.values().iterator().next())
                    .map(String::toLowerCase)
                    .containsExactly("user_id", "audio_stream_id");
        }
    }

    @Test
    @DisplayName("MySQL이 아니면(H2) 인덱스를 건드리지 않고 성공 처리된다")
    void noOpOnNonMySql() throws Exception {
        String url = "jdbc:h2:mem:v61-non-mysql;MODE=MySQL;DB_CLOSE_DELAY=-1";
        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE audio_stream (audio_stream_id BIGINT PRIMARY KEY, path VARCHAR(255) NOT NULL)");
            statement.execute("CREATE UNIQUE INDEX UKr5ycn0rqc2x8ckbyiv4rywnmn ON audio_stream (path)");
        }

        Flyway.configure()
                .dataSource(url, "sa", "")
                .baselineOnMigrate(true)
                .baselineVersion("60")
                .load()
                .migrate();

        try (Connection connection = DriverManager.getConnection(url, "sa", "")) {
            assertThat(V61__rename_stream_unique_constraints.uniqueIndexes(connection, "AUDIO_STREAM").keySet())
                    .map(String::toLowerCase)
                    .containsExactly("ukr5ycn0rqc2x8ckbyiv4rywnmn");
        }
    }
}
