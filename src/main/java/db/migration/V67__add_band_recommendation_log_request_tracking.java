package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Locale;

// 추천 응답 단위 요청 ID(request_id), 노출 화면(surface), 추천 경유 클릭 시각(clicked_at) 추가.
// 기존 노출 로그에는 값이 없으므로 모두 NULL 허용.
// (request_id, band_id) 인덱스 : 클릭 시 해당 노출 행을 찾아 clicked_at을 찍는 UPDATE용.
//
// band_recommendation_log는 Hibernate ddl-auto가 만드는 테이블이라 빈 DB에서는 아직 없을 수 있다 (V45 참고).
// 그 경우와 MySQL이 아닌 경우(H2 테스트)는 스킵한다.
public class V67__add_band_recommendation_log_request_tracking extends BaseJavaMigration {

    private static final String TABLE_NAME = "band_recommendation_log";
    private static final String INDEX_NAME = "idx_band_recommendation_log_request_band";

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        if (!connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("mysql")) {
            return;
        }
        String table = findTable(connection, TABLE_NAME);
        if (table == null) {
            return;
        }

        try (Statement statement = connection.createStatement()) {
            if (!columnExists(connection, table, "request_id")) {
                statement.execute("ALTER TABLE `" + table + "` ADD COLUMN `request_id` VARCHAR(36) NULL");
            }
            if (!columnExists(connection, table, "surface")) {
                statement.execute("ALTER TABLE `" + table + "` ADD COLUMN `surface` "
                        + "ENUM('RECOMMEND_LIST','FAN_HOME') NULL");
            }
            if (!columnExists(connection, table, "clicked_at")) {
                statement.execute("ALTER TABLE `" + table + "` ADD COLUMN `clicked_at` DATETIME(6) NULL");
            }
            if (!indexExists(connection, table, INDEX_NAME)) {
                statement.execute("CREATE INDEX " + INDEX_NAME + " ON `" + table + "` (request_id, band_id)");
            }
        }
    }

    private String findTable(Connection connection, String expectedName) throws Exception {
        DatabaseMetaData metadata = connection.getMetaData();
        try (ResultSet tables = metadata.getTables(
                connection.getCatalog(), connection.getSchema(), "%", new String[]{"TABLE"})) {
            while (tables.next()) {
                String name = tables.getString("TABLE_NAME");
                if (expectedName.equalsIgnoreCase(name)) return name;
            }
        }
        return null;
    }

    private boolean columnExists(Connection connection, String table, String expected) throws Exception {
        try (ResultSet columns = connection.getMetaData().getColumns(
                connection.getCatalog(), connection.getSchema(), table, "%")) {
            while (columns.next()) {
                if (expected.equalsIgnoreCase(columns.getString("COLUMN_NAME"))) return true;
            }
        }
        return false;
    }

    private boolean indexExists(Connection connection, String table, String expected) throws Exception {
        try (ResultSet indexes = connection.getMetaData().getIndexInfo(
                connection.getCatalog(), connection.getSchema(), table, false, false)) {
            while (indexes.next()) {
                if (expected.equalsIgnoreCase(indexes.getString("INDEX_NAME"))) return true;
            }
        }
        return false;
    }
}
