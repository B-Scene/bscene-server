package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Locale;

/**
 * 게시물·댓글 신고 테이블(content_report) 생성 (#480).
 * 신고 사유 ReportType에 PRIVACY(개인정보 노출)가 추가되어, 같은 enum을 쓰는
 * 라이브 신고 이력(report_history)의 report_type ENUM 컬럼도 함께 확장한다.
 * 확장하지 않으면 라이브 신고에서 PRIVACY 저장이 MySQL에서 실패한다.
 */
public class V64__create_content_report extends BaseJavaMigration {

    // 기존 값 뒤에 PRIVACY를 붙인다. 맨 끝에 추가해야 MySQL이 테이블 재작성(COPY) 없이 INSTANT로 처리한다.
    // STRING 매핑이라 ENUM 안의 순서는 동작에 영향이 없다 (ReportType 선언 순서와 달라도 된다)
    private static final String REPORT_TYPE_ENUM =
            "ENUM('SPAM','ABUSE','SEXUAL','VIOLENCE','COPYRIGHT','ETC','PRIVACY')";

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        // H2 테스트 DB는 ddl-auto가 엔티티 기준으로 만든다
        if (!connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("mysql")) {
            return;
        }

        try (Statement statement = connection.createStatement()) {
            statement.execute(contentReportTableSql());

            String reportHistory = findTable(connection, "report_history");
            String extendSql = reportHistory == null ? null : extendReportTypeSql(connection, reportHistory);
            if (extendSql != null) {
                statement.execute(extendSql);
            }
        }
    }

    // 대상·신고자는 FK 없이 ID만 보관한다 (게시물·댓글 삭제나 회원 탈퇴 후에도 신고 이력 보존)
    private String contentReportTableSql() {
        return "CREATE TABLE IF NOT EXISTS `content_report` ("
                + "`id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, "
                + "`created_at` DATETIME(6) NOT NULL, `updated_at` DATETIME(6) NOT NULL, "
                + "`target_type` ENUM('POST','COMMENT') NOT NULL, `target_id` BIGINT NOT NULL, "
                + "`reporter_id` BIGINT NOT NULL, "
                + "`comment_writer_id` BIGINT NULL, `comment_content` VARCHAR(500) NULL, "
                + "`report_type` " + REPORT_TYPE_ENUM + " NOT NULL, "
                + "`detail` VARCHAR(500) NULL, "
                + "`discord_notified_at` DATETIME(6) NULL, "
                + "UNIQUE KEY `uk_content_report_reporter_target` (`reporter_id`, `target_type`, `target_id`))";
    }

    // report_type이 ENUM 컬럼일 때만 값 목록을 넓힌다 (NULL 허용 여부는 기존 컬럼 그대로)
    private String extendReportTypeSql(Connection connection, String table) throws Exception {
        String sql = "SELECT DATA_TYPE, IS_NULLABLE FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = 'report_type'";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            try (ResultSet column = statement.executeQuery()) {
                if (!column.next() || !"enum".equalsIgnoreCase(column.getString("DATA_TYPE"))) {
                    return null;
                }
                String nullable = "YES".equalsIgnoreCase(column.getString("IS_NULLABLE")) ? " NULL" : " NOT NULL";
                return "ALTER TABLE " + quote(table) + " MODIFY COLUMN `report_type` " + REPORT_TYPE_ENUM + nullable;
            }
        }
    }

    private String findTable(Connection connection, String expectedName) throws Exception {
        try (ResultSet tables = connection.getMetaData().getTables(
                connection.getCatalog(), connection.getSchema(), "%", new String[]{"TABLE"})) {
            while (tables.next()) {
                String table = tables.getString("TABLE_NAME");
                if (expectedName.equalsIgnoreCase(table)) {
                    return table;
                }
            }
        }
        return null;
    }

    private String quote(String identifier) {
        return "`" + identifier.replace("`", "``") + "`";
    }
}
