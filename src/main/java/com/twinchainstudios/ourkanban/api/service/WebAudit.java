package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiContext;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.model.domain.Project;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Records actions taken through the web app (REST and WebSocket) in the activity log.
 * Calls made while serving a public API request are skipped: the API layer logs those
 * itself with richer detail, so nothing is logged twice.
 */
@Component
public class WebAudit {

    private final ActivityService activity;

    public WebAudit(@Lazy ActivityService activity) {
        this.activity = activity;
    }

    private static boolean insideApi() {
        return ApiContext.peek() != null;
    }

    public void project(String event, Project p, String subjectType, String subjectPrefix, Long subjectId, String label,
                        Diff changes, Map<String, Object> data, Long userId, String username) {
        if (insideApi() || p == null) return;
        try {
            activity.event(event)
                    .actor(userId, username, "WEB")
                    .project(p.getWorkGroup() == null ? null : p.getWorkGroup().getId(), p.getId())
                    .subject(subjectType, subjectPrefix == null ? null : Ids.enc(subjectPrefix, subjectId), label)
                    .changes(changes).data(data).save();
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(WebAudit.class).warn("Could not record {}: {}", event, e.getMessage());
        }
    }

    public void workGroup(String event, Long workGroupId, String subjectType, String subjectId, String label,
                          Map<String, Object> data, Long userId, String username) {
        if (insideApi()) return;
        try {
            activity.event(event).actor(userId, username, "WEB").workGroup(workGroupId)
                    .subject(subjectType, subjectId, label).data(data).save();
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(WebAudit.class).warn("Could not record {}: {}", event, e.getMessage());
        }
    }

    public void user(String event, Long userId, String username, Diff changes) {
        if (insideApi()) return;
        try {
            activity.event(event).actor(userId, username, "WEB")
                    .subject("USER", Ids.enc(Ids.USER, userId), username).changes(changes).save();
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(WebAudit.class).warn("Could not record {}: {}", event, e.getMessage());
        }
    }
}
