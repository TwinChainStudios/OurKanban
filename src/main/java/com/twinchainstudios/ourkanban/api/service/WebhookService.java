package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.Webhook;
import com.twinchainstudios.ourkanban.api.model.WebhookDelivery;
import com.twinchainstudios.ourkanban.api.repo.DeliveryRepo;
import com.twinchainstudios.ourkanban.api.repo.WebhookRepo;
import com.twinchainstudios.ourkanban.api.web.ActivityController;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.WorkGroup;
import com.twinchainstudios.ourkanban.repository.domain.ProjectRepository;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Turns activity entries into webhook deliveries and sends them: HMAC-signed POSTs,
 * retried with backoff, endpoints disabled after many consecutive failures.
 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);
    static final Duration[] BACKOFF = {Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30),
            Duration.ofHours(2), Duration.ofHours(6), Duration.ofHours(24)};
    static final int DISABLE_AFTER = 20;

    private final WebhookRepo webhooks;
    private final DeliveryRepo deliveries;
    private final ProjectRepository projects;
    private final WorkGroupRepository groups;
    private final Access access;
    private final ActivityService activity;
    private final Views views;
    private final TransactionTemplate tx;
    private final boolean enabled;

    public WebhookService(WebhookRepo webhooks, DeliveryRepo deliveries, ProjectRepository projects, WorkGroupRepository groups,
                          Access access, ActivityService activity, Views views, PlatformTransactionManager tm,
                          @Value("${app.webhooks.enabled:true}") boolean enabled) {
        this.webhooks = webhooks;
        this.deliveries = deliveries;
        this.projects = projects;
        this.groups = groups;
        this.access = access;
        this.activity = activity;
        this.views = views;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.enabled = enabled;
    }

    @PostConstruct
    void register() {
        activity.addListener(this::onActivity);
    }

    public static String newSecret() {
        return "whsec_" + Hashing.randomToken(40);
    }

    // ---------- fan-out ----------

    void onActivity(Map<String, Object> entry) {
        String event = (String) entry.get("event");
        tx.executeWithoutResult(s -> {
            for (Webhook w : webhooks.findByActiveTrue()) {
                if (!ActivityController.eventMatcher(w.events).test(event)) continue;
                if (!mayReceive(w, entry)) continue;
                enqueue(w, event, entry);
            }
        });
    }

    private boolean mayReceive(Webhook w, Map<String, Object> entry) {
        Long projectId = Ids.tryDec(Ids.PROJECT, (String) entry.get("projectId"));
        Long groupId = Ids.tryDec(Ids.WORKGROUP, (String) entry.get("workGroupId"));
        List<String> only = J.csv(w.projectIds);
        if (projectId != null) {
            if (!only.isEmpty() && !only.contains(Ids.enc(Ids.PROJECT, projectId))) return false;
            Project p = projects.findById(projectId).orElse(null);
            return p != null && access.permissions(p, w.userId).contains("WEBHOOK_MANAGE");
        }
        if (!only.isEmpty()) return false;
        if (groupId != null) {
            WorkGroup g = groups.findById(groupId).orElse(null);
            return g != null && g.hasMember(w.userId);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> actor = (Map<String, Object>) entry.get("actor");
        return actor != null && Ids.enc(Ids.USER, w.userId).equals(actor.get("userId"));
    }

    public WebhookDelivery enqueue(Webhook w, String event, Map<String, Object> entry) {
        WebhookDelivery d = new WebhookDelivery();
        d.webhookId = w.id;
        d.event = event;
        d.activityId = Ids.tryDec(Ids.ACTIVITY, (String) entry.get("id"));
        deliveries.save(d);
        d.payload = views.writeJson(J.obj(
                "id", Ids.enc(Ids.DELIVERY, d.id),
                "event", event,
                "createdAt", Instant.now(),
                "webhookId", Ids.enc(Ids.WEBHOOK, w.id),
                "data", entry));
        return d;
    }

    // ---------- sending ----------

    @Scheduled(fixedDelayString = "${app.webhooks.poll-ms:3000}", initialDelay = 5000)
    public void sendDue() {
        if (!enabled) return;
        List<Long> due = tx.execute(s -> deliveries.findTop50ByStatusAndNextAttemptAtBeforeOrderByIdAsc("PENDING", Instant.now())
                .stream().map(d -> d.id).toList());
        if (due == null) return;
        for (Long id : due) {
            try {
                attempt(id);
            } catch (Exception e) {
                log.warn("Webhook delivery {} crashed", id, e);
            }
        }
    }

    /** One delivery attempt, synchronously. Used by the scheduler and by ping. */
    public WebhookDelivery attempt(Long deliveryId) {
        record Job(String url, String secret, String payload, String event) {}
        Job job = tx.execute(s -> {
            WebhookDelivery d = deliveries.findById(deliveryId).orElse(null);
            if (d == null) return null;
            Webhook w = webhooks.findById(d.webhookId).orElse(null);
            if (w == null) return null;
            return new Job(w.url, w.secret, d.payload, d.event);
        });
        if (job == null) return null;
        long t = Instant.now().getEpochSecond();
        String sig = Hashing.hmacSha256Hex(job.secret, t + "." + job.payload);
        int status = 0;
        String body;
        try {
            SafeHttp.Result r = SafeHttp.request("POST", job.url, Map.of(
                    "Content-Type", "application/json",
                    "OurKanban-Event", job.event,
                    "OurKanban-Delivery", Ids.enc(Ids.DELIVERY, deliveryId),
                    "OurKanban-Signature", "t=" + t + ",v1=" + sig), job.payload.getBytes(StandardCharsets.UTF_8), 64 * 1024, Duration.ofSeconds(10));
            status = r.status();
            body = new String(r.body(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            body = "Error: " + e.getMessage();
        }
        int finalStatus = status;
        String finalBody = body.length() > 2000 ? body.substring(0, 2000) : body;
        return tx.execute(s -> {
            WebhookDelivery d = deliveries.findById(deliveryId).orElseThrow();
            Webhook w = webhooks.findById(d.webhookId).orElse(null);
            d.attempts++;
            d.lastAttemptAt = Instant.now();
            d.responseStatus = finalStatus == 0 ? null : finalStatus;
            d.responseBody = finalBody;
            boolean ok = finalStatus >= 200 && finalStatus < 300;
            if (ok) {
                d.status = "DELIVERED";
            } else if (d.attempts > BACKOFF.length) {
                d.status = "FAILED";
            } else {
                d.status = "PENDING";
                d.nextAttemptAt = Instant.now().plus(BACKOFF[d.attempts - 1]);
            }
            if (w != null) {
                w.lastStatus = d.responseStatus;
                w.lastDeliveryAt = d.lastAttemptAt;
                w.consecutiveFailures = ok ? 0 : w.consecutiveFailures + 1;
                if (w.consecutiveFailures >= DISABLE_AFTER && w.active) {
                    w.active = false;
                    w.disabledAt = Instant.now();
                    log.info("Webhook {} disabled after {} consecutive failures", w.id, w.consecutiveFailures);
                }
            }
            return d;
        });
    }
}
