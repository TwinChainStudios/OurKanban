package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.model.ApiKey;
import com.twinchainstudios.ourkanban.api.model.TrashItem;
import com.twinchainstudios.ourkanban.api.model.UserPreferences;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.domain.WorkGroup;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import com.twinchainstudios.ourkanban.repository.auth.WorkGroupJoinRequestRepository;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import com.twinchainstudios.ourkanban.service.domain.BlackboardImageStorageService;
import com.twinchainstudios.ourkanban.service.domain.PdfStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Retention and housekeeping for the public API's tables. */
@Service
public class Maintenance {

    private static final Logger log = LoggerFactory.getLogger(Maintenance.class);

    private final IdempotencyRepo idempotency;
    private final ApiRequestLogRepo requestLog;
    private final TrashRepo trash;
    private final ActivityRepo activity;
    private final UserPreferencesRepo prefs;
    private final UserRepository users;
    private final WorkGroupRepository groups;
    private final WorkGroupJoinRequestRepository joins;
    private final ApiKeyRepo keys;
    private final WebhookRepo webhooks;
    private final OAuthService oauth;
    private final BlackboardImageStorageService images;
    private final PdfStorageService pdfs;
    private final Views views;
    private final FileStore files;
    private final UploadLinks uploadLinks;

    public Maintenance(IdempotencyRepo idempotency, ApiRequestLogRepo requestLog, TrashRepo trash, ActivityRepo activity,
                       UserPreferencesRepo prefs, UserRepository users, WorkGroupRepository groups, WorkGroupJoinRequestRepository joins,
                       ApiKeyRepo keys, WebhookRepo webhooks, BlackboardImageStorageService images, PdfStorageService pdfs,
                       Views views, OAuthService oauth, FileStore files, UploadLinks uploadLinks) {
        this.uploadLinks = uploadLinks;
        this.files = files;
        this.oauth = oauth;
        this.views = views;
        this.idempotency = idempotency;
        this.requestLog = requestLog;
        this.trash = trash;
        this.activity = activity;
        this.prefs = prefs;
        this.users = users;
        this.groups = groups;
        this.joins = joins;
        this.keys = keys;
        this.webhooks = webhooks;
        this.images = images;
        this.pdfs = pdfs;
    }

    @Scheduled(cron = "0 17 * * * *")
    @Transactional
    public void hourly() {
        Instant now = Instant.now();
        int idem = idempotency.purge(now.minus(Duration.ofHours(24)));
        // Blackboard files of expired element snapshots are only removed now, so restores keep working for 30 days.
        List<TrashItem> expired = new ArrayList<>();
        for (TrashItem t : trash.findAll()) if (t.expiresAt != null && t.expiresAt.isBefore(now)) expired.add(t);
        for (TrashItem t : expired) {
            for (Long elementId : elementIds(t)) {
                try {
                    images.delete(elementId);
                    pdfs.delete(elementId);
                } catch (Exception e) {
                    log.debug("Could not remove files of element {}", elementId);
                }
            }
        }
        int trashed = trash.purge(now);
        int temporary = files.purgeTemporary(now);
        uploadLinks.purge(now);
        if (idem + trashed + temporary > 0) log.info("Maintenance: purged {} idempotency records, {} trash items, {} temporary files", idem, trashed, temporary);
    }

    /** The blackboard elements a trash item holds: itself, or everything on a deleted board. */
    private List<Long> elementIds(TrashItem t) {
        if ("ELEMENT".equals(t.type)) return List.of(t.originalId);
        if (!"BLACKBOARD".equals(t.type) || !(views.readJson(t.snapshot) instanceof Map<?, ?> s) || !(s.get("elements") instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().map(e -> Ids.tryDec(Ids.ELEMENT, String.valueOf(((Map<?, ?>) e).get("id")))).filter(Objects::nonNull).toList();
    }

    @Scheduled(cron = "0 42 3 * * *")
    @Transactional
    public void daily() {
        Instant now = Instant.now();
        int logs = requestLog.purge(now.minus(Duration.ofDays(30)));
        int entries = activity.purge(now.minus(Duration.ofDays(365)));
        oauth.purge(now);
        log.info("Maintenance: purged {} request logs, {} activity entries", logs, entries);
    }

    /** Accounts whose 7-day deletion grace period has passed. */
    @Scheduled(cron = "0 */15 * * * *")
    @Transactional
    public void processAccountDeletions() {
        for (UserPreferences p : prefs.findByDeletionScheduledAtBefore(Instant.now())) {
            User u = users.findById(p.userId).orElse(null);
            p.deletionScheduledAt = null;
            if (u == null) continue;
            for (WorkGroup g : groups.findByUsers_Id(u.getId())) {
                if (g.isLeader(u.getId())) {
                    User heir = g.getUsers().stream().filter(x -> !x.getId().equals(u.getId())).findFirst().orElse(null);
                    if (heir == null) {
                        joins.findByWorkGroup(g).forEach(joins::delete);
                        groups.delete(g);
                        continue;
                    }
                    g.setLeader(heir);
                }
                g.getUsers().remove(u);
            }
            for (ApiKey k : keys.findByUserIdAndRevokedAtIsNullOrderByIdDesc(u.getId())) k.revokedAt = Instant.now();
            oauth.revokeAll(u.getId());
            webhooks.deleteAll(webhooks.findByUserIdOrderByIdDesc(u.getId()));
            users.delete(u); // soft delete (see User's @SQLDelete)
            log.info("Deleted account {} after its grace period", u.getId());
        }
    }
}
