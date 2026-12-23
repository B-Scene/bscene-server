package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.Statement;
import java.util.Locale;

// 고아 파일 정리 후보 테이블 (MediaCleanupCandidate)
public class V62__add_media_cleanup_candidate extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        if (!connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("mysql")) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS `media_cleanup_candidate` ("
                    + "`id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, "
                    + "`object_key` VARCHAR(512) NOT NULL, "
                    + "`due_at` DATETIME(6) NOT NULL, "
                    + "`attempts` INT NOT NULL DEFAULT 0, "
                    + "`created_at` DATETIME(6) NOT NULL, "
                    + "`updated_at` DATETIME(6) NOT NULL, "
                    + "KEY `idx_media_cleanup_candidate_due` (`due_at`))");
        }
    }
}
