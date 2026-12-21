package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.Webhook;
import com.twinchainstudios.ourkanban.api.model.WebhookDelivery;
import com.twinchainstudios.ourkanban.api.repo.DeliveryRepo;
import com.twinchainstudios.ourkanban.api.repo.WebhookRepo;
import com.twinchainstudios.ourkanban.api.service.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/v1/webhooks")
@Transactional
public class WebhooksController {

    private final Access access;
    private final Views views;
    private final WebhookRepo webhooks;
    private final DeliveryRepo deliveries;
    private final WebhookService service;
    private final ActivityService activity;

    public WebhooksController(Access access, Views views, WebhookRepo webhooks, DeliveryRepo deliveries,
                              WebhookService service, ActivityService activity) {
        this.access = access;
        this.views = views;
        this.webhooks = webhooks;
        this.deliveries = deliveries;
        this.service = service;
        this.activity = activity;
    }

    private Map<String, Object> view(Webhook w, boolean withSecret) {
        Map<String, Object> m = J.obj(
                "id", Ids.enc(Ids.WEBHOOK, w.id),
                "url", w.url,
                "events", J.csv(w.events),
                "projectIds", J.csv(w.projectIds),
                "description", w.description,
                "active", w.active,
                "disabledAt", w.disabledAt,
                "consecutiveFailures", w.consecutiveFailures,
                "lastStatus", w.lastStatus,
                "lastDeliveryAt", w.lastDeliveryAt,
                "createdAt", w.createdAt,
                "updatedAt", w.updatedAt);
        if (withSecret) m.put("secret", w.secret);
        return m;
    }

    private Webhook find(String id) {
        return webhooks.findById(Ids.dec(Ids.WEBHOOK, id)).filter(w -> w.userId.equals(access.ctx().userId))
                .orElseThrow(() -> ApiException.notFound("Webhook"));
    }

    private void apply(Webhook w, Patch b, boolean creating) {
        if (creating || b.has("url")) {
            String url = b.requireStr("url");
            if (url.length() > 2000) throw ApiException.invalid("url", "too_long", "must be at most 2000 characters");
            try {
                java.net.URI u = SafeHttp.check(url);
                if (!"https".equalsIgnoreCase(u.getScheme())) throw new IllegalArgumentException("webhook URLs must use https");
            } catch (IllegalArgumentException e) {
                throw ApiException.invalid("url", "unsafe", e.getMessage());
            }
            w.url = url;
        }
        if (creating || b.has("events")) {
            List<String> events = b.strList("events");
            if (events == null || events.isEmpty()) throw ApiException.invalid("events", "required", "must list at least one event or pattern (e.g. `task.*`, `*`)");
            for (String e : events) {
                boolean known = ActivityService.EVENT_TYPES.stream().anyMatch(ActivityController.eventMatcher(e));
                if (!known) throw ApiException.invalid("events", "unknown", "`" + e + "` matches no event type; see GET /webhooks/event-types");
            }
            w.events = String.join(",", new LinkedHashSet<>(events));
        }
        if (b.has("projectIds")) {
            List<Long> ids = b.ids("projectIds", Ids.PROJECT);
            if (ids != null) for (Long id : ids) access.projectById(id, "WEBHOOK_MANAGE");
            w.projectIds = ids == null || ids.isEmpty() ? null : J.joinCsv(ids.stream().map(id -> Ids.enc(Ids.PROJECT, id)).toList());
        }
        if (b.has("description")) w.description = b.str("description", 1000);
        if (b.has("active")) {
            boolean active = Boolean.TRUE.equals(b.bool("active"));
            if (active && !w.active) {
                w.consecutiveFailures = 0;
                w.disabledAt = null;
            }
            w.active = active;
        }
    }

    @GetMapping
    @RequireScope("webhooks:manage")
    public Map<String, Object> list(HttpServletRequest req) {
        List<Webhook> list = webhooks.findByUserIdOrderByIdDesc(access.ctx().userId);
        return ListQuery.of(req).page(list, Map.of("createdAt", Comparator.comparing((Webhook w) -> w.id)), w -> view(w, false));
    }

    @PostMapping
    @RequireScope("webhooks:manage")
    public ResponseEntity<Object> create(@RequestBody(required = false) JsonNode body) {
        if (webhooks.findByUserIdOrderByIdDesc(access.ctx().userId).size() >= 25) throw ApiException.conflict("You can have at most 25 webhooks");
        Webhook w = new Webhook();
        w.userId = access.ctx().userId;
        apply(w, new Patch(body), true);
        w.secret = WebhookService.newSecret();
        webhooks.save(w);
        activity.event("webhook.created").subject("WEBHOOK", Ids.enc(Ids.WEBHOOK, w.id), w.url).data(J.obj("events", J.csv(w.events))).save();
        return ResponseEntity.status(201).body(view(w, true));
    }

    @GetMapping("/{webhookId}")
    @RequireScope("webhooks:manage")
    public Map<String, Object> get(@PathVariable String webhookId) {
        return view(find(webhookId), false);
    }

    @PatchMapping("/{webhookId}")
    @RequireScope("webhooks:manage")
    public Map<String, Object> update(@PathVariable String webhookId, @RequestBody(required = false) JsonNode body) {
        Webhook w = find(webhookId);
        apply(w, new Patch(body), false);
        w.updatedAt = Instant.now();
        activity.event("webhook.updated").subject("WEBHOOK", webhookId, w.url).save();
        return view(w, false);
    }

    @DeleteMapping("/{webhookId}")
    @RequireScope("webhooks:manage")
    public ResponseEntity<Void> delete(@PathVariable String webhookId) {
        Webhook w = find(webhookId);
        deliveries.deleteAll(deliveries.findByWebhookIdOrderByIdDesc(w.id));
        activity.event("webhook.deleted").subject("WEBHOOK", webhookId, w.url).save();
        webhooks.delete(w);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{webhookId}/rotate-secret")
    @RequireScope("webhooks:manage")
    public Map<String, Object> rotate(@PathVariable String webhookId) {
        Webhook w = find(webhookId);
        w.secret = WebhookService.newSecret();
        w.updatedAt = Instant.now();
        activity.event("webhook.updated").subject("WEBHOOK", webhookId, w.url).data(J.obj("secretRotated", true)).save();
        return view(w, true);
    }

    @PostMapping("/{webhookId}/ping")
    @RequireScope("webhooks:manage")
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public Map<String, Object> ping(@PathVariable String webhookId) {
        Long deliveryId = new org.springframework.transaction.support.TransactionTemplate(txManager).execute(s -> {
            Webhook w = find(webhookId);
            return service.enqueue(w, "ping", J.obj("id", null, "event", "ping", "occurredAt", Instant.now(),
                    "data", J.obj("message", "Hello from OurKanban"))).id;
        });
        WebhookDelivery d = service.attempt(deliveryId);
        return delivery(d, true);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.transaction.PlatformTransactionManager txManager;

    private Map<String, Object> delivery(WebhookDelivery d, boolean withPayload) {
        Map<String, Object> m = J.obj(
                "id", Ids.enc(Ids.DELIVERY, d.id),
                "webhookId", Ids.enc(Ids.WEBHOOK, d.webhookId),
                "event", d.event,
                "activityId", Ids.enc(Ids.ACTIVITY, d.activityId),
                "status", d.status,
                "attempts", d.attempts,
                "responseStatus", d.responseStatus,
                "responseBody", d.responseBody,
                "nextAttemptAt", "PENDING".equals(d.status) ? d.nextAttemptAt : null,
                "lastAttemptAt", d.lastAttemptAt,
                "createdAt", d.createdAt);
        if (withPayload) m.put("payload", views.readJson(d.payload));
        return m;
    }

    @GetMapping("/{webhookId}/deliveries")
    @RequireScope("webhooks:manage")
    public Map<String, Object> deliveries(@PathVariable String webhookId, HttpServletRequest req) {
        Webhook w = find(webhookId);
        ListQuery q = ListQuery.of(req);
        String status = q.param("status");
        List<WebhookDelivery> list = deliveries.findByWebhookIdOrderByIdDesc(w.id).stream()
                .filter(d -> status == null || status.equalsIgnoreCase(d.status)).toList();
        return q.page(list, Map.of("createdAt", Comparator.comparing((WebhookDelivery d) -> d.id)), d -> delivery(d, false));
    }

    @PostMapping("/{webhookId}/deliveries/{deliveryId}/redeliver")
    @RequireScope("webhooks:manage")
    public ResponseEntity<Object> redeliver(@PathVariable String webhookId, @PathVariable String deliveryId) {
        Webhook w = find(webhookId);
        WebhookDelivery old = deliveries.findById(Ids.dec(Ids.DELIVERY, deliveryId)).filter(d -> d.webhookId.equals(w.id))
                .orElseThrow(() -> ApiException.notFound("Delivery"));
        WebhookDelivery d = new WebhookDelivery();
        d.webhookId = w.id;
        d.event = old.event;
        d.activityId = old.activityId;
        d.payload = old.payload;
        deliveries.save(d);
        return ResponseEntity.status(202).body(delivery(d, false));
    }
}
