package com.twinchainstudios.ourkanban.api.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

/**
 * ddl-auto=update only adds: it never widens columns or drops constraints. The few such changes
 * an existing database needs are applied here, once, on MySQL. No data is modified.
 */
@Component
public class SchemaPatcher implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SchemaPatcher.class);
    private final DataSource dataSource;

    public SchemaPatcher(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        try (Connection c = dataSource.getConnection()) {
            if (!c.getMetaData().getDatabaseProductName().toLowerCase().contains("mysql")) return;
        } catch (Exception e) {
            log.warn("Schema patches skipped: {}", e.getMessage());
            return;
        }
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        allowSeveralBlackboards(jdbc);
        widenTaskDescription(jdbc);
    }

    /**
     * Projects used to have exactly one blackboard, enforced by a unique index on
     * blackboards.project_id. ddl-auto=update never drops it. The foreign key needs some
     * index on the column, so the plain one must exist before the unique one goes.
     */
    private void allowSeveralBlackboards(JdbcTemplate jdbc) {
        try {
            List<String> unique = jdbc.queryForList(
                    "SELECT INDEX_NAME FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                            + "AND TABLE_NAME = 'blackboards' AND INDEX_NAME <> 'PRIMARY' AND NON_UNIQUE = 0 "
                            + "GROUP BY INDEX_NAME HAVING COUNT(*) = 1 AND MAX(COLUMN_NAME) = 'project_id'", String.class);
            if (unique.isEmpty()) return;
            Integer plain = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                            + "AND TABLE_NAME = 'blackboards' AND COLUMN_NAME = 'project_id' AND SEQ_IN_INDEX = 1 AND NON_UNIQUE = 1", Integer.class);
            if (plain == null || plain == 0) jdbc.execute("CREATE INDEX idx_blackboards_project ON blackboards (project_id)");
            for (String index : unique) jdbc.execute("ALTER TABLE blackboards DROP INDEX `" + index.replace("`", "``") + "`");
            log.info("Projects can now have several blackboards (dropped unique index {})", unique);
        } catch (Exception e) {
            log.error("Could not drop the one-blackboard-per-project index; creating more blackboards will fail", e);
        }
    }

    private void widenTaskDescription(JdbcTemplate jdbc) {
        try {
            Integer len = jdbc.queryForObject(
                    "SELECT CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                            + "AND TABLE_NAME = 'tasks' AND COLUMN_NAME = 'description'", Integer.class);
            if (len != null && len < 5000) {
                jdbc.execute("ALTER TABLE tasks MODIFY description VARCHAR(5000)");
                log.info("Widened tasks.description to 5000 characters");
            }
        } catch (Exception e) {
            log.warn("Schema patch skipped: {}", e.getMessage());
        }
    }
}
