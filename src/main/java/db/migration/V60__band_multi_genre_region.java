package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * 밴드 장르·지역 복수 선택 도입.
 * 1) band_genres / band_regions 컬렉션 테이블 생성
 * 2) 기존 Band.genre / Band.region 값을 새 테이블로 백필
 * 3) Band.genre / Band.region 컬럼 제거 (엔티티가 더 이상 매핑하지 않는 NOT NULL 컬럼이라 남겨두면 INSERT 실패)
 */
public class V60__band_multi_genre_region extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();

        String bandTable = findTable(connection, "Band");
        if (bandTable == null) {
            return;
        }

        String bandIdColumn = findColumn(connection, bandTable, "id");
        if (bandIdColumn == null) {
            return;
        }

        boolean mysql = connection.getMetaData()
                .getDatabaseProductName()
                .toLowerCase()
                .contains("mysql");

        migrateValues(connection, bandTable, bandIdColumn, mysql,
                "band_genres", "genre", "uk_band_genres_band_genre", "fk_band_genres_band");
        migrateValues(connection, bandTable, bandIdColumn, mysql,
                "band_regions", "region", "uk_band_regions_band_region", "fk_band_regions_band");
    }

    private void migrateValues(
            Connection connection,
            String bandTable,
            String bandIdColumn,
            boolean mysql,
            String collectionTable,
            String valueColumn,
            String uniqueName,
            String foreignKeyName
    ) throws Exception {
        if (findTable(connection, collectionTable) == null) {
            execute(connection, "CREATE TABLE " + quote(collectionTable, mysql) + " ("
                    + quote("band_id", mysql) + " BIGINT NOT NULL, "
                    + quote(valueColumn, mysql) + " VARCHAR(30) NOT NULL, "
                    + "CONSTRAINT " + quote(uniqueName, mysql)
                    + " UNIQUE (" + quote("band_id", mysql) + ", " + quote(valueColumn, mysql) + "), "
                    + "CONSTRAINT " + quote(foreignKeyName, mysql)
                    + " FOREIGN KEY (" + quote("band_id", mysql) + ") "
                    + "REFERENCES " + quote(bandTable, mysql) + " (" + quote(bandIdColumn, mysql) + ") "
                    + "ON DELETE CASCADE"
                    + ")");
        }

        String legacyColumn = findColumn(connection, bandTable, valueColumn);
        if (legacyColumn == null) {
            return;
        }

        // 재실행돼도 중복 INSERT가 나지 않도록 이미 옮겨진 (band_id, 값)은 건너뛴다
        execute(connection, "INSERT INTO " + quote(collectionTable, mysql)
                + " (" + quote("band_id", mysql) + ", " + quote(valueColumn, mysql) + ") "
                + "SELECT b." + quote(bandIdColumn, mysql) + ", b." + quote(legacyColumn, mysql)
                + " FROM " + quote(bandTable, mysql) + " b"
                + " WHERE b." + quote(legacyColumn, mysql) + " IS NOT NULL"
                + " AND NOT EXISTS (SELECT 1 FROM " + quote(collectionTable, mysql) + " c"
                + " WHERE c." + quote("band_id", mysql) + " = b." + quote(bandIdColumn, mysql)
                + " AND c." + quote(valueColumn, mysql) + " = b." + quote(legacyColumn, mysql) + ")");

        execute(connection, "ALTER TABLE " + quote(bandTable, mysql)
                + " DROP COLUMN " + quote(legacyColumn, mysql));
    }

    private void execute(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private String findTable(
            Connection connection,
            String expectedName
    ) throws Exception {
        try (ResultSet tables = connection.getMetaData().getTables(
                connection.getCatalog(),
                connection.getSchema(),
                "%",
                new String[]{"TABLE"}
        )) {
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
        try (ResultSet columns = connection.getMetaData().getColumns(
                connection.getCatalog(),
                connection.getSchema(),
                tableName,
                "%"
        )) {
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
        return mysql
                ? "`" + identifier + "`"
                : "\"" + identifier + "\"";
    }
}
