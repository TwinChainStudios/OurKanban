package com.twinchainstudios.ourkanban.api.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Fills in the dates of rows that existed before {@code created_at} and {@code updated_at} did,
 * from the activity log. Rows with nothing in the log keep null: their dates are not known.
 */
@Component
public class TimestampBackfill implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(TimestampBackfill.class);
    private final JdbcTemplate jdbc;

    public TimestampBackfill(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        fill("work_groups", Ids.WORKGROUP, "workgroup.created");
        fill("projects", Ids.PROJECT, "project.created");
        fill("project_members", Ids.MEMBER, "member.added");
        fill("tasks", Ids.TASK, "task.created");
        fill("events", Ids.EVENT, "event.created");
    }

    private void fill(String table, String prefix, String createdEvent) {
        try {
            String entries = "FROM activity_entries a WHERE a.subject_id = CONCAT('" + prefix + "_', " + table + ".id)";
            String created = entries + " AND a.event = '" + createdEvent + "'";
            int n = jdbc.update("UPDATE " + table + " SET created_at = (SELECT MIN(a.occurred_at) " + created + ") "
                    + "WHERE created_at IS NULL AND EXISTS (SELECT 1 " + created + ")");
            jdbc.update("UPDATE " + table + " SET updated_at = (SELECT MAX(a.occurred_at) " + entries + ") "
                    + "WHERE updated_at IS NULL AND EXISTS (SELECT 1 " + entries + ")");
            if (n > 0) log.info("Recovered the creation date of {} rows in {}", n, table);
        } catch (Exception e) {
            log.warn("Could not recover dates in {}: {}", table, e.getMessage());
        }
    }
}
