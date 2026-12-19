package db.migration;

import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * #441 stream 도메인 unique 제약 이름 지정.
 * <p>
 * 엔티티에 @UniqueConstraint(name = ...)만 붙이면
 * - 운영(ddl-auto: validate): Hibernate 자동 이름(UK…)이 그대로 남아 제약 이름 → 에러 코드 매핑이 맞지 않고
 * - dev(ddl-auto: update): Hibernate는 같은 이름의 인덱스가 없으면 새로 만들기 때문에, 같은 컬럼의 unique 인덱스가 하나 더 생긴다.
 * Flyway가 Hibernate(EntityManagerFactory)보다 먼저 실행되므로, 여기서 기존 인덱스를 새 이름으로 바꿔 두면
 * 이어서 도는 ddl-auto: update는 새 이름이 이미 있다고 보고 건너뛴다.
 * <p>
 * 대상 테이블마다 컬럼 조합(순서 포함)이 같은 unique 인덱스를 메타데이터로 찾아
 * - 새 이름이 이미 있으면: 같은 컬럼 조합의 나머지 unique 인덱스는 중복이므로 제거
 * - 새 이름이 없으면: 하나를 새 이름으로 RENAME 하고 나머지는 제거
 * - 같은 컬럼 조합의 unique 인덱스가 없으면: 아무것도 하지 않는다 (중복 데이터가 있을 수 있어 새로 만들지 않음)
 * 몇 번을 다시 실행해도 결과가 같다.
 * <p>
 * RENAME INDEX·DROP INDEX 문법이 MySQL 전용이라 MySQL에서만 실행한다.
 * H2 테스트 DB는 Flyway 이후 Hibernate가 새 이름으로 바로 만든다.
 * 대상마다 이름 변경·중복 삭제·건너뜀 결과를 로그로 남긴다.
 */
@Slf4j
public class V61__rename_stream_unique_constraints extends BaseJavaMigration {

    // 테이블·컬럼 후보는 물리 이름(snake_case)과 혹시 남아 있을 수 있는 camelCase 이름을 함께 둔다 (V13 방식)
    static final List<Target> TARGETS = List.of(
            new Target(
                    List.of("audio_stream"),
                    List.of(List.of("path")),
                    "uk_audio_stream_path"
            ),
            new Target(
                    List.of("stream_member"),
                    List.of(List.of("path")),
                    "uk_stream_member_path"
            ),
            new Target(
                    List.of("stream_replay"),
                    List.of(List.of("s3_key", "s3key")),
                    "uk_stream_replay_s3_key"
            ),
            new Target(
                    List.of("live_alarm", "LiveAlarm"),
                    List.of(List.of("audio_stream_id", "audioStreamId"), List.of("user_id", "userId")),
                    "uk_live_alarm_stream_user"
            )
    );

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        boolean mysql = connection.getMetaData()
                .getDatabaseProductName()
                .toLowerCase()
                .contains("mysql");

        if (!mysql) {
            log.info("V61: MySQL이 아니라 건너뜀");
            return;
        }

        for (Target target : TARGETS) {
            String table = findTable(connection, target.tableCandidates());
            if (table == null) {
                log.info("V61 {}: 테이블 없음, 건너뜀", target.constraintName());
                continue;
            }

            List<String> columns = findColumns(connection, table, target.columnCandidates());
            if (columns == null) {
                log.info("V61 {}: {} 테이블에 대상 컬럼 없음, 건너뜀", target.constraintName(), table);
                continue;
            }

            RenamePlan plan = plan(uniqueIndexes(connection, table), columns, target.constraintName());
            apply(connection, table, target.constraintName(), plan);
        }
    }

    /**
     * 같은 컬럼 조합(순서 포함)의 unique 인덱스 중 무엇을 새 이름으로 바꾸고 무엇을 지울지 정한다.
     * 컬럼 순서가 다른 인덱스는 외래 키가 기대고 있을 수 있어 건드리지 않는다.
     */
    static RenamePlan plan(
            Map<String, List<String>> uniqueIndexes,
            List<String> columns,
            String constraintName
    ) {
        boolean hasConstraintName = false;
        List<String> sameColumnIndexes = new ArrayList<>();

        for (Map.Entry<String, List<String>> index : uniqueIndexes.entrySet()) {
            boolean sameColumns = equalsIgnoreCase(index.getValue(), columns);

            if (constraintName.equalsIgnoreCase(index.getKey())) {
                // 새 이름이 다른 컬럼에 쓰이고 있으면 RENAME이 실패하거나 엉뚱한 인덱스가 남으므로 바로 알린다
                if (!sameColumns) {
                    throw new IllegalStateException(constraintName + " 인덱스가 다른 컬럼 조합 "
                            + index.getValue() + "에 이미 존재합니다. 기대한 컬럼: " + columns);
                }
                hasConstraintName = true;
                continue;
            }

            if (sameColumns) {
                sameColumnIndexes.add(index.getKey());
            }
        }

        if (hasConstraintName || sameColumnIndexes.isEmpty()) {
            return new RenamePlan(hasConstraintName, null, List.copyOf(sameColumnIndexes));
        }

        return new RenamePlan(
                false,
                sameColumnIndexes.get(0),
                List.copyOf(sameColumnIndexes.subList(1, sameColumnIndexes.size()))
        );
    }

    private void apply(
            Connection connection,
            String table,
            String constraintName,
            RenamePlan plan
    ) throws Exception {
        // 같은 컬럼 조합의 unique 인덱스가 없으면 운영에서 유니크가 보장되지 않는 상태라 확인이 필요하다
        if (!plan.alreadyNamed() && plan.renameFrom() == null) {
            log.warn("V61 {}.{}: 같은 컬럼 조합의 unique 인덱스가 없어 건너뜀 (유니크 미보장, 확인 필요)", table, constraintName);
            return;
        }

        if (plan.alreadyNamed() && plan.drops().isEmpty()) {
            log.info("V61 {}.{}: 이미 새 이름, 건너뜀", table, constraintName);
            return;
        }

        try (Statement statement = connection.createStatement()) {
            // MySQL 5.7+ : 인덱스 이름만 바꾸는 메타데이터 변경이라 테이블을 다시 만들지 않는다
            if (plan.renameFrom() != null) {
                statement.execute("ALTER TABLE " + quote(table)
                        + " RENAME INDEX " + quote(plan.renameFrom())
                        + " TO " + quote(constraintName));
                log.info("V61 {}.{}: {} 에서 이름 변경", table, constraintName, plan.renameFrom());
            }

            // 같은 컬럼 조합의 unique 인덱스가 하나는 남아 있으므로 외래 키용 인덱스가 사라지지 않는다
            for (String duplicate : plan.drops()) {
                statement.execute("ALTER TABLE " + quote(table)
                        + " DROP INDEX " + quote(duplicate));
                log.info("V61 {}.{}: 중복 unique 인덱스 {} 삭제", table, constraintName, duplicate);
            }
        }
    }

    /**
     * 인덱스 이름 → 컬럼 목록(인덱스 내 순서대로). PRIMARY 키는 제외한다.
     */
    static Map<String, List<String>> uniqueIndexes(Connection connection, String table) throws Exception {
        Map<String, TreeMap<Short, String>> ordered = new LinkedHashMap<>();

        try (ResultSet indexes = connection.getMetaData().getIndexInfo(
                connection.getCatalog(),
                connection.getSchema(),
                table,
                true,
                false
        )) {
            while (indexes.next()) {
                String indexName = indexes.getString("INDEX_NAME");
                String columnName = indexes.getString("COLUMN_NAME");

                if (indexName == null || columnName == null) {
                    continue;
                }
                if ("PRIMARY".equalsIgnoreCase(indexName)
                        || indexName.toUpperCase().startsWith("PRIMARY_KEY")) {
                    continue;
                }

                ordered.computeIfAbsent(indexName, key -> new TreeMap<>())
                        .put(indexes.getShort("ORDINAL_POSITION"), columnName);
            }
        }

        Map<String, List<String>> result = new LinkedHashMap<>();
        ordered.forEach((indexName, columns) -> result.put(indexName, List.copyOf(columns.values())));
        return result;
    }

    private String findTable(Connection connection, List<String> candidates) throws Exception {
        DatabaseMetaData metadata = connection.getMetaData();
        try (ResultSet tables = metadata.getTables(
                connection.getCatalog(), connection.getSchema(), "%", new String[]{"TABLE"})) {
            while (tables.next()) {
                String tableName = tables.getString("TABLE_NAME");
                for (String candidate : candidates) {
                    if (candidate.equalsIgnoreCase(tableName)) {
                        return tableName;
                    }
                }
            }
        }
        return null;
    }

    // 컬럼 후보 묶음마다 실제 컬럼 이름을 찾는다. 하나라도 없으면 null
    private List<String> findColumns(
            Connection connection,
            String table,
            List<List<String>> columnCandidates
    ) throws Exception {
        List<String> actualColumns = new ArrayList<>();
        DatabaseMetaData metadata = connection.getMetaData();
        try (ResultSet columns = metadata.getColumns(
                connection.getCatalog(), connection.getSchema(), table, "%")) {
            while (columns.next()) {
                actualColumns.add(columns.getString("COLUMN_NAME"));
            }
        }

        List<String> found = new ArrayList<>();
        for (List<String> candidates : columnCandidates) {
            String match = actualColumns.stream()
                    .filter(actual -> candidates.stream().anyMatch(actual::equalsIgnoreCase))
                    .findFirst()
                    .orElse(null);
            if (match == null) {
                return null;
            }
            found.add(match);
        }
        return found;
    }

    private static boolean equalsIgnoreCase(List<String> left, List<String> right) {
        if (left.size() != right.size()) {
            return false;
        }
        for (int i = 0; i < left.size(); i++) {
            if (!left.get(i).equalsIgnoreCase(right.get(i))) {
                return false;
            }
        }
        return true;
    }

    private String quote(String identifier) {
        return "`" + identifier + "`";
    }

    record Target(
            List<String> tableCandidates,
            List<List<String>> columnCandidates,
            String constraintName
    ) {
    }

    // alreadyNamed: 새 이름이 이미 있음, renameFrom: 새 이름으로 바꿀 인덱스 (없으면 null), drops: 지울 중복 인덱스
    record RenamePlan(boolean alreadyNamed, String renameFrom, List<String> drops) {
    }
}
