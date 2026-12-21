package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Locale;

/**
 * 회원 탈퇴 시 생년월일·성별을 파기하기 위해 User.birth_date, User.gender 를 NULL 허용으로 바꾸고,
 * 이미 탈퇴한 회원의 값도 지운다 (#520).
 * <p>
 * User 테이블은 Hibernate DDL 로 만들어져 컬럼 타입(gender 는 MySQL 네이티브 ENUM)이 환경마다 다를 수 있으므로
 * information_schema 의 COLUMN_TYPE 을 그대로 써서 NULL 허용만 바꾼다.
 * H2(테스트)는 Flyway 실행 시점에 User 테이블이 없고 이후 엔티티 기준으로 생성되므로 건너뛴다.
 */
public class V61__nullable_user_birth_date_gender extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        boolean mysql = connection.getMetaData().getDatabaseProductName()
                .toLowerCase(Locale.ROOT).contains("mysql");
        if (!mysql) {
            return;
        }

        String table = findTable(connection, "user");
        if (table == null) {
            return;
        }

        boolean hasBirthDate = makeNullable(connection, table, "birth_date");
        boolean hasGender = makeNullable(connection, table, "gender");
        if (!hasColumn(connection, table, "status")) {
            return;
        }

        StringBuilder assignments = new StringBuilder();
        if (hasBirthDate) {
            assignments.append("`birth_date` = NULL");
        }
        if (hasGender) {
            if (!assignments.isEmpty()) {
                assignments.append(", ");
            }
            assignments.append("`gender` = NULL");
        }
        if (assignments.isEmpty()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE `" + table + "` SET " + assignments + " WHERE `status` = 'DELETED'");
        }
    }

    // 컬럼이 있으면 NULL 허용으로 바꾸고 true. 없으면 false
    private boolean makeNullable(Connection connection, String table, String column) throws Exception {
        String columnType = null;
        String isNullable = null;
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COLUMN_TYPE, IS_NULLABLE FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?")) {
            statement.setString(1, table);
            statement.setString(2, column);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    columnType = resultSet.getString("COLUMN_TYPE");
                    isNullable = resultSet.getString("IS_NULLABLE");
                }
            }
        }
        if (columnType == null) {
            return false;
        }
        if (!"YES".equalsIgnoreCase(isNullable)) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("ALTER TABLE `" + table + "` MODIFY COLUMN `" + column + "` " + columnType + " NULL");
            }
        }
        return true;
    }

    private String findTable(Connection connection, String expectedName) throws Exception {
        try (ResultSet tables = connection.getMetaData().getTables(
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

    private boolean hasColumn(Connection connection, String table, String expectedName) throws Exception {
        try (ResultSet columns = connection.getMetaData().getColumns(
                connection.getCatalog(), connection.getSchema(), table, "%")) {
            while (columns.next()) {
                if (expectedName.equalsIgnoreCase(columns.getString("COLUMN_NAME"))) {
                    return true;
                }
            }
        }
        return false;
    }
}
