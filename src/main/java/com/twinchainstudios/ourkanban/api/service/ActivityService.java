package com.twinchainstudios.ourkanban.api.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.twinchainstudios.ourkanban.api.core.ApiContext;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.J;
import com.twinchainstudios.ourkanban.api.model.ActivityEntry;
import com.twinchainstudios.ourkanban.api.repo.ActivityRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The single place that records changes. Every write, from /v1, the web app's REST calls
 * or the WebSocket channel, ends up here. Entries are saved in the caller's transaction
 * (so a rolled back or dry-run change leaves no trace) and published to live listeners
 * (SSE, STOMP, webhooks) only after commit.
 */
@Service
public class ActivityService {

    private static final Logger log = LoggerFactory.getLogger(ActivityService.class);

    public static final List<String> EVENT_TYPES = List.of(
            "workgroup.created", "workgroup.updated", "workgroup.deleted", "workgroup.transferred",
            "workgroup.member_removed", "workgroup.member_left", "workgroup.member_joined",
            "invitation.created", "invitation.revoked", "invitation.accepted", "invitation.declined",
            "project.created", "project.updated", "project.deleted", "project.archived", "project.unarchived",
            "project.moved", "project.duplicated", "project.exported", "project.imported", "project.template_saved",
            "project.custom_fields_updated",
            "member.added", "member.updated", "member.assigned", "member.removed", "member.left",
            "role.created", "role.updated", "role.deleted",
            "column.created", "column.updated", "column.deleted", "column.reordered",
            "drawer.created", "drawer.updated", "drawer.deleted", "drawer.reordered", "blackboard.reordered",
            "task.created", "task.updated", "task.moved", "task.deleted", "task.archived", "task.restored", "task.duplicated",
            "label.created", "label.updated", "label.deleted",
            "comment.created", "comment.updated", "comment.deleted", "comment.reacted",
            "checklist.created", "checklist.updated", "checklist.deleted",
            "attachment.created", "attachment.deleted", "dependency.created", "dependency.deleted",
            "event.created", "event.updated", "event.deleted", "event.restored", "event.rsvp",
            "blackboard.created", "blackboard.updated", "blackboard.deleted", "blackboard.restored",
            "element.created", "element.updated", "element.deleted", "element.restored",
            "theme.created", "theme.updated", "theme.activated", "theme.deactivated", "theme.deleted",
            "file.uploaded", "file.deleted", "announcement.created", "announcement.deleted",
            "user.updated", "apikey.created", "apikey.updated", "apikey.rotated", "apikey.revoked", "app.authorized", "app.revoked",
            "webhook.created", "webhook.updated", "webhook.deleted", "ping");

    private final ActivityRepo repo;
    private final ObjectMapper mapper;
    private final SimpMessagingTemplate stomp;
    private final List<Consumer<Map<String, Object>>> listeners = new CopyOnWriteArrayList<>();

    public ActivityService(ActivityRepo repo, ObjectMapper mapper, @Lazy SimpMessagingTemplate stomp) {
        this.repo = repo;
        this.mapper = mapper;
        this.stomp = stomp;
    }

    public void addListener(Consumer<Map<String, Object>> listener) {
        listeners.add(listener);
    }

    public Builder event(String event) {
        return new Builder(event);
    }

    public final class Builder {
        private final ActivityEntry e = new ActivityEntry();
        private Map<String, Object> changes;
        private Map<String, Object> data;
        private ApiContext actor = ApiContext.current();

        Builder(String event) { e.event = event; }

        public Builder project(Long workGroupId, Long projectId) { e.workGroupId = workGroupId; e.projectId = projectId; return this; }
        public Builder workGroup(Long workGroupId) { e.workGroupId = workGroupId; return this; }
        public Builder subject(String type, String id, String label) {
            e.subjectType = type;
            e.subjectId = id;
            e.subjectLabel = label != null && label.length() > 500 ? label.substring(0, 500) : label;
            return this;
        }
        public Builder changes(Diff d) { this.changes = d == null || d.isEmpty() ? null : d.map(); return this; }
        public Builder data(Map<String, Object> data) { this.data = data; return this; }
        /** For callers outside an HTTP request (WebSocket handlers). */
        public Builder actor(Long userId, String username, String source) {
            ApiContext c = new ApiContext();
            c.userId = userId;
            c.username = username;
            c.source = source;
            this.actor = c;
            return this;
        }

        public ActivityEntry save() {
            if (actor != null) {
                e.userId = actor.userId;
                e.username = actor.username;
                e.apiKeyId = actor.apiKeyId;
                e.appId = actor.grantId;
                e.agent = actor.agent;
                e.agentReason = actor.agentReason;
                e.source = actor.source;
                e.requestId = actor.requestId;
                e.ip = actor.ip;
                e.userAgent = actor.userAgent;
                e.actorType = actor.apiKeyId != null ? "API_KEY" : actor.grantId != null ? "OAUTH_APP" : "USER";
            } else {
                e.actorType = "SYSTEM";
                e.source = "SYSTEM";
            }
            try {
                e.changes = changes == null ? null : mapper.writeValueAsString(changes);
                e.data = data == null ? null : mapper.writeValueAsString(data);
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
            ActivityEntry saved = repo.save(e);
            afterCommit(() -> publish(saved));
            return saved;
        }
    }

    private static void afterCommit(Runnable r) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() { r.run(); }
            });
        } else {
            r.run();
        }
    }

    private void publish(ActivityEntry entry) {
        Map<String, Object> json = toJson(entry, false);
        try {
            if (entry.projectId != null) stomp.convertAndSend("/topic/projects/" + entry.projectId, json);
        } catch (Exception ex) {
            log.debug("STOMP publish failed: {}", ex.getMessage());
        }
        for (Consumer<Map<String, Object>> l : listeners) {
            try {
                l.accept(json);
            } catch (Exception ex) {
                log.warn("Activity listener failed", ex);
            }
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> toJson(ActivityEntry a, boolean includeIp) {
        Map<String, Object> actor = J.obj(
                "type", a.actorType,
                "userId", Ids.enc(Ids.USER, a.userId),
                "username", a.username,
                "apiKeyId", Ids.enc(Ids.KEY, a.apiKeyId),
                "appId", a.appId == null ? null : Ids.enc(Ids.GRANT, a.appId),
                "agent", a.agent,
                "agentReason", a.agentReason);
        Map<String, Object> out = J.obj(
                "id", Ids.enc(Ids.ACTIVITY, a.id),
                "event", a.event,
                "occurredAt", a.occurredAt,
                "actor", actor,
                "source", a.source,
                "workGroupId", Ids.enc(Ids.WORKGROUP, a.workGroupId),
                "projectId", Ids.enc(Ids.PROJECT, a.projectId),
                "subject", J.obj("type", a.subjectType, "id", a.subjectId, "label", a.subjectLabel),
                "changes", read(a.changes),
                "data", read(a.data),
                "requestId", a.requestId);
        if (includeIp) {
            out.put("ip", a.ip);
            out.put("userAgent", a.userAgent);
        }
        return out;
    }

    private Object read(String json) {
        if (json == null) return null;
        try {
            return mapper.readValue(json, Object.class);
        } catch (Exception e) {
            return null;
        }
    }
}
