package com.twinchainstudios.ourkanban.api.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * ddl-auto=update never widens existing columns, so columns whose length grew for the API
 * are widened here, once, on MySQL.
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
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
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
