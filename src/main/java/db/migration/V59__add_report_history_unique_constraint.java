package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;

// 라이브 신고 이력에 (라이브, 신고자, 대상) unique 제약 추가 (#480, #409 중복 신고 방지의 최종 방어선)
public class V59__add_report_history_unique_constraint extends BaseJavaMigration {

    private static final String CONSTRAINT_NAME = "uk_report_history_live_reporter_target";

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        boolean mysql = connection.getMetaData().getDatabaseProductName()
                .toLowerCase()
                .contains("mysql");

        // 신규 DB는 ddl-auto가 엔티티의 제약과 함께 테이블을 만들므로 건너뛴다
        String table = findTable(connection, "report_history");
        if (table == null) {
            return;
        }

        String idColumn = findColumn(connection, table, "id");
        String streamColumn = findColumn(connection, table, "audio_stream_id");
        String reporterColumn = findColumn(connection, table, "reporter_id");
        String targetColumn = findColumn(connection, table, "target_user_id");
        if (idColumn == null || streamColumn == null || reporterColumn == null || targetColumn == null) {
            return;
        }

        if (hasIndex(connection, table, CONSTRAINT_NAME)) {
            return;
        }

        // 제약 추가 전에 기존 중복 행을 정리한다.
        // 남기는 기준: 조합마다 가장 먼저 접수된 행(id 최소). 최초 신고의 접수 시각·사유·채팅 스냅샷을 보존하고,
        // 뒤의 행은 같은 신고자가 같은 대상을 반복 접수한 것이라 지운다 (V14와 같은 기준)
        String dedupSql = "DELETE FROM " + quote(table, mysql)
                + " WHERE " + quote(idColumn, mysql) + " NOT IN ("
                + "SELECT keep_id FROM ("
                + "SELECT MIN(" + quote(idColumn, mysql) + ") AS keep_id FROM " + quote(table, mysql)
                + " GROUP BY " + quote(streamColumn, mysql) + ", " + quote(reporterColumn, mysql)
                + ", " + quote(targetColumn, mysql)
                + ") AS keeper)";

        String constraintSql = "ALTER TABLE " + quote(table, mysql)
                + " ADD CONSTRAINT " + quote(CONSTRAINT_NAME, mysql)
                + " UNIQUE (" + quote(streamColumn, mysql) + ", " + quote(reporterColumn, mysql)
                + ", " + quote(targetColumn, mysql) + ")";

        try (Statement statement = connection.createStatement()) {
            statement.execute(dedupSql);
            statement.execute(constraintSql);
        }
    }

    private boolean hasIndex(Connection connection, String tableName, String indexName) throws Exception {
        DatabaseMetaData metadata = connection.getMetaData();
        try (ResultSet indexes = metadata.getIndexInfo(
                connection.getCatalog(), connection.getSchema(), tableName, false, false)) {
            while (indexes.next()) {
                String name = indexes.getString("INDEX_NAME");
                if (indexName.equalsIgnoreCase(name)) {
                    return true;
                }
            }
        }
        return false;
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

    private String findColumn(
            Connection connection,
            String tableName,
            String expectedName
    ) throws Exception {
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

    private String quote(String identifier, boolean mysql) {
        return mysql ? "`" + identifier + "`" : "\"" + identifier + "\"";
    }
}
