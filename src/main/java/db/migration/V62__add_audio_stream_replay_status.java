package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;

/*
 * audio_stream.replay_status(다시보기 생성 상태) 추가와 기존 데이터 보정.
 * Flyway가 Hibernate(ddl-auto:update)보다 먼저 실행되므로, 기존 행이 있는 테이블에 NOT NULL 컬럼을
 * 기본값 NONE과 함께 직접 추가한다 (Hibernate가 기본값 없이 붙이면 기존 행 값이 enum으로 읽히지 않을 수 있음).
 *
 * 보정 기준
 * - stream_replay 행이 있는 라이브 → READY: 배포 전에는 행이 있으면 목록·재생에 노출됐으므로 노출을 유지한다
 * - 행은 없지만 등록 완료 알림을 보낸 라이브 → EXPIRED: 완료 후 보관 기간(72시간)이 지나 삭제된 다시보기
 * - 그 외 → NONE. 배포 시점에 행 없이 업로드 중이던 라이브는 완료 판정 때 NONE에서 바로 READY로 바뀐다
 */
public class V62__add_audio_stream_replay_status extends BaseJavaMigration {

    private static final String STATUS_COLUMN = "replay_status";

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        boolean mysql = connection.getMetaData().getDatabaseProductName()
                .toLowerCase()
                .contains("mysql");

        String streamTable = findTable(connection, "audio_stream");
        if (streamTable == null) {
            return;
        }

        String statusColumn = findColumn(connection, streamTable, STATUS_COLUMN);
        if (statusColumn == null) {
            // MySQL은 Hibernate가 @Enumerated(STRING)에 생성하는 ENUM 타입과 맞춘다 (값 추가 시 MODIFY 마이그레이션 필요)
            String type = mysql
                    ? "ENUM('NONE','UPLOADING','READY','EXPIRED')"
                    : "VARCHAR(20)";
            execute(connection, "ALTER TABLE " + quote(streamTable, mysql)
                    + " ADD COLUMN " + quote(STATUS_COLUMN, mysql) + " " + type
                    + " DEFAULT 'NONE' NOT NULL");
            statusColumn = STATUS_COLUMN;
        }

        String replayTable = findTable(connection, "stream_replay");
        if (replayTable == null) {
            return;
        }

        String streamId = findColumn(connection, streamTable, "audio_stream_id");
        String replayStreamId = findColumn(connection, replayTable, "audio_stream_id");
        if (streamId == null || replayStreamId == null) {
            return;
        }

        String hasReplay = "EXISTS (SELECT 1 FROM " + quote(replayTable, mysql) + " r"
                + " WHERE r." + quote(replayStreamId, mysql)
                + " = " + quote(streamTable, mysql) + "." + quote(streamId, mysql) + ")";

        // NONE인 행만 바꿔 재실행해도 이미 보정·전이된 상태를 덮지 않는다
        execute(connection, "UPDATE " + quote(streamTable, mysql)
                + " SET " + quote(statusColumn, mysql) + " = 'READY'"
                + " WHERE " + quote(statusColumn, mysql) + " = 'NONE'"
                + " AND " + hasReplay);

        String notificationSentAt = findColumn(connection, streamTable, "replay_notification_sent_at");
        if (notificationSentAt == null) {
            return;
        }

        execute(connection, "UPDATE " + quote(streamTable, mysql)
                + " SET " + quote(statusColumn, mysql) + " = 'EXPIRED'"
                + " WHERE " + quote(statusColumn, mysql) + " = 'NONE'"
                + " AND " + quote(notificationSentAt, mysql) + " IS NOT NULL"
                + " AND NOT " + hasReplay);
    }

    private String findTable(Connection connection, String expectedName) throws Exception {
        DatabaseMetaData metadata = connection.getMetaData();
        try (ResultSet tables = metadata.getTables(
                connection.getCatalog(), connection.getSchema(), "%", new String[]{"TABLE"})) {
            while (tables.next()) {
                String tableName = tables.getString("TABLE_NAME");
                if (expectedName.equalsIgnoreCase(tableName)) {
                    return tableName;
                }
            }
        }
        return null;
    }

    private String findColumn(Connection connection, String tableName, String expectedName) throws Exception {
        DatabaseMetaData metadata = connection.getMetaData();
        try (ResultSet columns = metadata.getColumns(
                connection.getCatalog(), connection.getSchema(), tableName, "%")) {
            while (columns.next()) {
                String columnName = columns.getString("COLUMN_NAME");
                if (expectedName.equalsIgnoreCase(columnName)) {
                    return columnName;
                }
            }
        }
        return null;
    }

    private void execute(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private String quote(String identifier, boolean mysql) {
        return mysql ? "`" + identifier + "`" : "\"" + identifier + "\"";
    }
}
