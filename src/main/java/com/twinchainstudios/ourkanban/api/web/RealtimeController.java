package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.ActivityEntry;
import com.twinchainstudios.ourkanban.api.model.Job;
import com.twinchainstudios.ourkanban.api.repo.ActivityRepo;
import com.twinchainstudios.ourkanban.api.repo.JobRepo;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.repository.domain.ProjectRepository;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Server-sent events, batched operations and background jobs. */
@RestController
@RequestMapping("/v1")
public class RealtimeController {

    private static final int MAX_STREAMS_PER_USER = 5;
    private static final int BATCH_MAX = 50;
    private static final Pattern REF = Pattern.compile("\\$ref:([A-Za-z0-9_-]+)((?:\\.[A-Za-z0-9_]+)*)");

    private final Access access;
    private final Views views;
    private final ActivityService activity;
    private final ActivityRepo activityRepo;
    private final ProjectRepository projects;
    private final JobRepo jobs;
    private final InternalDispatcher dispatcher;
    private final TransactionTemplate tx;

    private record Stream(Long userId, SseEmitter emitter, Set<Long> projectIds, Predicate<String> events) {}
    private final List<Stream> streams = new CopyOnWriteArrayList<>();

    public RealtimeController(Access access, Views views, ActivityService activity, ActivityRepo activityRepo,
                              ProjectRepository projects, JobRepo jobs, InternalDispatcher dispatcher, PlatformTransactionManager tm) {
        this.access = access;
        this.views = views;
        this.activity = activity;
        this.activityRepo = activityRepo;
        this.projects = projects;
        this.jobs = jobs;
        this.dispatcher = dispatcher;
        this.tx = new TransactionTemplate(tm);
    }

    // ---------- SSE ----------

    @PostConstruct
    void listen() {
        activity.addListener(this::broadcast);
    }

    private void broadcast(Map<String, Object> entry) {
        Long projectId = Ids.tryDec(Ids.PROJECT, (String) entry.get("projectId"));
        if (projectId == null) return;
        String event = (String) entry.get("event");
        for (Stream s : streams) {
            if (!s.projectIds.contains(projectId) || !s.events.test(event)) continue;
            send(s, (String) entry.get("id"), event, entry);
        }
    }

    private void send(Stream s, String id, String event, Object data) {
        try {
            s.emitter.send(SseEmitter.event().id(id).name(event).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            streams.remove(s);
            s.emitter.completeWithError(e);
        }
    }

    @Scheduled(fixedRate = 25_000)
    public void heartbeat() {
        for (Stream s : streams) {
            try {
                s.emitter.send(SseEmitter.event().comment("heartbeat"));
            } catch (IOException | IllegalStateException e) {
                streams.remove(s);
            }
        }
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RequireScope("activity:read")
    @Transactional(readOnly = true)
    public SseEmitter stream(@RequestParam(required = false) String projects, @RequestParam(required = false) String events,
                             HttpServletRequest req) {
        ApiContext c = access.ctx();
        if (streams.stream().filter(s -> s.userId.equals(c.userId)).count() >= MAX_STREAMS_PER_USER) {
            throw new ApiException(429, "too_many_streams", "At most " + MAX_STREAMS_PER_USER + " open streams per user");
        }
        Set<Long> ids = new HashSet<>();
        if (projects != null && !projects.isBlank()) {
            for (String id : J.csv(projects)) ids.add(access.project(id, "ACTIVITY_VIEW").getId());
        } else {
            for (Project p : this.projects.findAll()) if (access.canSee(p) && access.has(p, "ACTIVITY_VIEW")) ids.add(p.getId());
        }
        SseEmitter emitter = new SseEmitter(30 * 60 * 1000L);
        Stream s = new Stream(c.userId, emitter, ids, ActivityController.eventMatcher(events));
        String last = req.getHeader("Last-Event-ID");
        if (last == null) last = req.getParameter("lastEventId");
        Long after = last == null ? null : Ids.tryDec(Ids.ACTIVITY, last);
        if (after != null && !ids.isEmpty()) {
            List<ActivityEntry> missed = activityRepo.findByIdGreaterThanAndProjectIdInOrderByIdAsc(after, ids);
            for (ActivityEntry a : missed.subList(0, Math.min(missed.size(), 1000))) {
                if (s.events.test(a.event)) send(s, Ids.enc(Ids.ACTIVITY, a.id), a.event, activity.toJson(a, false));
            }
        }
        try {
            emitter.send(SseEmitter.event().name("ready").data(J.obj("projects", ids.stream().map(id -> Ids.enc(Ids.PROJECT, id)).toList())));
        } catch (IOException e) {
            return emitter;
        }
        emitter.onCompletion(() -> streams.remove(s));
        emitter.onTimeout(() -> streams.remove(s));
        emitter.onError(e -> streams.remove(s));
        streams.add(s);
        return emitter;
    }

    // ---------- batch ----------

    @PostMapping("/batch")
    @RequireScope("any")
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Map<String, Object> batch(@RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        Patch b = new Patch(body);
        List<Patch> ops = b.objList("operations");
        if (ops == null || ops.isEmpty()) throw ApiException.invalid("operations", "required", "must contain at least one operation");
        if (ops.size() > BATCH_MAX) throw ApiException.invalid("operations", "too_many", "at most " + BATCH_MAX + " operations");
        boolean atomic = Boolean.TRUE.equals(b.bool("atomic"));
        for (int i = 0; i < ops.size(); i++) {
            String path = ops.get(i).str("path");
            String method = ops.get(i).str("method");
            if (path == null || method == null) throw ApiException.invalid("operations[" + i + "]", "required", "needs method and path");
            if (!Set.of("GET", "POST", "PUT", "PATCH", "DELETE").contains(method.toUpperCase()))
                throw ApiException.invalid("operations[" + i + "].method", "enum", "must be GET, POST, PUT, PATCH or DELETE");
            String bare = path.startsWith("/v1/") ? path.substring(3) : path;
            if (bare.startsWith("/batch") || bare.startsWith("/mcp") || bare.startsWith("/stream"))
                throw ApiException.invalid("operations[" + i + "].path", "not_allowed", "cannot be nested in a batch");
        }
        List<Object> results = new ArrayList<>();
        if (!atomic) {
            run(ops, results, req, false);
            return J.obj("atomic", false, "results", results);
        }
        tx.executeWithoutResult(status -> {
            boolean failed = run(ops, results, req, true);
            if (failed) status.setRollbackOnly();
        });
        boolean failed = results.stream().anyMatch(r -> ((Number) ((Map<?, ?>) r).get("status")).intValue() >= 400);
        if (failed) {
            for (Object r : results) {
                @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) r;
                if (((Number) m.get("status")).intValue() < 400) m.put("rolledBack", true);
            }
        }
        return J.obj("atomic", true, "committed", !failed, "results", results);
    }

    /** Runs the operations in order; returns true when one failed (atomic mode stops there). */
    @SuppressWarnings("unchecked")
    private boolean run(List<Patch> ops, List<Object> results, HttpServletRequest req, boolean stopOnFailure) {
        Map<String, Object> byId = new HashMap<>();
        boolean failed = false;
        for (int i = 0; i < ops.size(); i++) {
            Patch op = ops.get(i);
            String id = Optional.ofNullable(op.str("id")).orElse(String.valueOf(i));
            Map<String, Object> result;
            try {
                String path = (String) resolve(op.str("path"), byId);
                if (path.startsWith("/v1/")) path = path.substring(3);
                Object body = op.has("body") && !op.isNull("body") ? resolve(views.readJson(op.get("body").toString()), byId) : null;
                InternalDispatcher.Result r = dispatcher.dispatch(req, op.str("method"), path, body);
                result = J.obj("id", id, "status", r.status(), "body", r.body());
            } catch (ApiException e) {
                result = J.obj("id", id, "status", e.status(), "body", ApiProblemHandler.body(e.status(), e.code(), e.getMessage(), e.extra()));
            }
            results.add(result);
            byId.put(id, result.get("body"));
            if (((Number) result.get("status")).intValue() >= 400) {
                failed = true;
                if (stopOnFailure) break;
            }
        }
        return failed;
    }

    /** Replaces `$ref:<opId>.field.sub` inside strings (and whole values) with earlier results. */
    @SuppressWarnings("unchecked")
    private Object resolve(Object value, Map<String, Object> byId) {
        if (value instanceof String s) {
            Matcher m = REF.matcher(s);
            if (m.matches()) return lookup(m.group(1), m.group(2), byId);
            StringBuilder sb = new StringBuilder();
            while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(String.valueOf(lookup(m.group(1), m.group(2), byId))));
            m.appendTail(sb);
            return sb.toString();
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> out.put((String) k, resolve(v, byId)));
            return out;
        }
        if (value instanceof List<?> list) return list.stream().map(v -> resolve(v, byId)).toList();
        return value;
    }

    private static Object lookup(String opId, String fields, Map<String, Object> byId) {
        if (!byId.containsKey(opId)) throw ApiException.badRequest("$ref:" + opId + " refers to an operation that has not run");
        Object cur = byId.get(opId);
        for (String f : fields.isEmpty() ? new String[0] : fields.substring(1).split("\\.")) {
            if (cur instanceof Map<?, ?> m) cur = m.get(f);
            else if (cur instanceof List<?> l && f.matches("\\d+") && Integer.parseInt(f) < l.size()) cur = l.get(Integer.parseInt(f));
            else throw ApiException.badRequest("$ref:" + opId + fields + " does not resolve");
        }
        return cur;
    }

    // ---------- jobs ----------

    private Job job(String jobId) {
        return jobs.findById(Ids.dec(Ids.JOB, jobId)).filter(j -> j.userId.equals(access.ctx().userId))
                .orElseThrow(() -> ApiException.notFound("Job"));
    }

    @GetMapping("/jobs/{jobId}")
    @RequireScope("any")
    @Transactional(readOnly = true)
    public Map<String, Object> getJob(@PathVariable String jobId) {
        return views.job(job(jobId));
    }

    @PostMapping("/jobs/{jobId}/cancel")
    @RequireScope("any")
    @Transactional
    public ResponseEntity<Object> cancel(@PathVariable String jobId) {
        Job j = job(jobId);
        if (Set.of("SUCCEEDED", "FAILED", "CANCELLED").contains(j.status)) throw ApiException.conflict("The job already finished (" + j.status + ")");
        j.cancelRequested = true;
        if (j.status.equals("QUEUED")) {
            j.status = "CANCELLED";
            j.finishedAt = java.time.Instant.now();
        }
        return ResponseEntity.ok(views.job(j));
    }
}
