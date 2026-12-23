package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.AttendeeRepo;
import com.twinchainstudios.ourkanban.api.repo.CalendarFeedRepo;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.ProjectRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.*;
import java.util.*;

@RestController("apiCalendarController")
@RequestMapping("/v1")
@Transactional
public class CalendarController {

    private final Access access;
    private final Views views;
    private final EventOps ops;
    private final AttendeeRepo attendees;
    private final CalendarFeedRepo feeds;
    private final ProjectRepository projects;
    private final ActivityService activity;

    public CalendarController(Access access, Views views, EventOps ops, AttendeeRepo attendees, CalendarFeedRepo feeds,
                              ProjectRepository projects, ActivityService activity) {
        this.access = access;
        this.views = views;
        this.ops = ops;
        this.attendees = attendees;
        this.feeds = feeds;
        this.projects = projects;
        this.activity = activity;
    }

    private static Instant bound(String field, String v, boolean end) {
        if (v == null) return null;
        if (v.length() == 10) {
            try {
                LocalDate d = LocalDate.parse(v);
                return (end ? d.plusDays(1) : d).atStartOfDay(ZoneOffset.UTC).toInstant();
            } catch (DateTimeException ex) {
                throw ApiException.invalid(field, "format", "must be a date or date-time");
            }
        }
        return Patch.parseInstant(field, v);
    }

    /** Occurrence start times of an event inside [from, to). Non-recurring events have at most one. */
    private List<Instant> occurrences(Event e, EventExt x, Instant from, Instant to) {
        Instant start = Views.utc(e.getDate());
        Instant lo = from == null ? Instant.MIN : from;
        Instant hi = to == null ? Instant.MAX : to;
        if (x.recurrence == null) {
            Instant end = x.endsAt != null ? x.endsAt : start;
            return !end.isBefore(lo) && start.isBefore(hi) ? List.of(start) : List.of();
        }
        Instant f = from == null ? start : from;
        Instant t = to == null ? f.plus(Duration.ofDays(366)) : to;
        return Recurrence.occurrences(start, x.recurrence, J.csvSet(x.exdates), f, t);
    }

    @GetMapping("/projects/{projectId}/calendar")
    @RequireScope("events:read")
    public Map<String, Object> calendar(@PathVariable String projectId, @RequestParam String from, @RequestParam String to,
                                        @RequestParam(required = false) String include) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Instant f = bound("from", from, false), t = bound("to", to, true);
        if (!t.isAfter(f)) throw ApiException.invalid("to", "before_from", "must be after from");
        if (Duration.between(f, t).toDays() > 400) throw ApiException.invalid("to", "range", "range is limited to 400 days");
        Set<String> inc = include == null ? Set.of("events", "tasks") : J.csvSet(include);
        List<Map<String, Object>> items = new ArrayList<>();
        if (inc.contains("events")) {
            for (Event e : p.getEvents()) {
                EventExt x = views.ext(e);
                Duration len = x.endsAt == null ? Duration.ZERO : Duration.between(Views.utc(e.getDate()), x.endsAt);
                for (Instant occ : occurrences(e, x, f, t)) {
                    items.add(J.obj("kind", "EVENT", "id", Ids.enc(Ids.EVENT, e.getId()),
                            "title", x.title != null ? x.title : e.getText(),
                            "type", e.getType() == null ? "MEETING" : e.getType().name().toUpperCase(),
                            "startsAt", occ, "endsAt", x.endsAt == null ? null : occ.plus(len), "allDay", x.allDay,
                            "recurring", x.recurrence != null,
                            "occurrenceDate", x.recurrence != null ? occ.atZone(ZoneOffset.UTC).toLocalDate() : null));
                }
            }
        }
        if (inc.contains("tasks")) {
            LocalDate fd = f.atZone(ZoneOffset.UTC).toLocalDate(), td = t.atZone(ZoneOffset.UTC).toLocalDate();
            Set<Long> done = views.doneColumnIds(p);
            for (Task task : p.getTasks()) {
                LocalDate s = task.getStartDate() != null ? task.getStartDate() : task.getEndDate();
                LocalDate e = task.getEndDate() != null ? task.getEndDate() : task.getStartDate();
                if (s == null || views.ext(task).archived) continue;
                if (e.isBefore(fd) || !s.isBefore(td)) continue;
                items.add(J.obj("kind", "TASK", "id", Ids.enc(Ids.TASK, task.getId()), "title", task.getTitle(),
                        "startDate", s, "endDate", e, "priority", task.getPriority() == null ? "MEDIUM" : task.getPriority().name(),
                        "status", task.getColumn() != null && done.contains(task.getColumn().getId()) ? "DONE" : "OPEN",
                        "allDay", true));
            }
        }
        items.sort(Comparator.comparing(m -> String.valueOf(m.getOrDefault("startsAt", m.get("startDate")))));
        return J.obj("from", f, "to", t, "data", items);
    }

    @GetMapping("/projects/{projectId}/events")
    @RequireScope("events:read")
    public Map<String, Object> list(@PathVariable String projectId, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        ListQuery q = ListQuery.of(req);
        Instant f = bound("from", q.param("from"), false), t = bound("to", q.param("to"), true);
        String type = q.param("type");
        EventType et = type == null ? null : EventOps.type(Patch.of(J.obj("type", type)));
        Long attendee = q.param("attendeeId") == null ? null
                : q.param("attendeeId").equals("me") ? access.member(p).getId() : Ids.dec(Ids.MEMBER, q.param("attendeeId"));
        Set<Long> withAttendee = attendee == null ? null : new HashSet<>(attendees.findByEventIdIn(p.getEvents().stream().map(Event::getId).toList())
                .stream().filter(a -> a.memberId.equals(attendee)).map(a -> a.eventId).toList());
        List<Event> list = p.getEvents().stream()
                .filter(e -> et == null || e.getType() == et)
                .filter(e -> withAttendee == null || withAttendee.contains(e.getId()))
                .filter(e -> (f == null && t == null) || !occurrences(e, views.ext(e), f, t).isEmpty())
                .sorted(Comparator.comparing(Event::getDate).thenComparing(Event::getId)).toList();
        Map<String, Comparator<Event>> sorts = Map.of(
                "startsAt", Comparator.comparing(Event::getDate),
                "createdAt", Comparator.comparing(e -> Optional.ofNullable(e.getCreatedAt()).orElse(Instant.EPOCH)),
                "updatedAt", Comparator.comparing(e -> Optional.ofNullable(Views.updatedAt(e, views.ext(e).createdAt, views.ext(e).updatedAt)).orElse(Instant.EPOCH)));
        return q.page(list, sorts, views::event);
    }

    @PostMapping("/projects/{projectId}/events")
    @RequireScope("events:write")
    public ResponseEntity<Object> create(@PathVariable String projectId, @RequestParam(defaultValue = "false") boolean dryRun,
                                         @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "EVENT_CREATE");
        Event e = ops.create(p, new Patch(body));
        return DryRun.finish(dryRun, 201, views.event(e));
    }

    @GetMapping("/projects/{projectId}/events/{eventId}")
    @RequireScope("events:read")
    public Map<String, Object> get(@PathVariable String projectId, @PathVariable String eventId, @RequestParam(required = false) String expand) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        Event e = ops.find(p, eventId);
        Map<String, Object> m = views.event(e);
        if (J.csvSet(expand).contains("rsvps")) m.put("rsvps", views.rsvps(e));
        return m;
    }

    private static LocalDate occurrence(String v) {
        if (v == null) return null;
        try { return LocalDate.parse(v); } catch (DateTimeException ex) { throw ApiException.invalid("occurrenceDate", "format", "must be YYYY-MM-DD"); }
    }

    @PatchMapping("/projects/{projectId}/events/{eventId}")
    @RequireScope("events:write")
    public ResponseEntity<Object> update(@PathVariable String projectId, @PathVariable String eventId,
                                         @RequestParam(required = false) String scope, @RequestParam(required = false) String occurrenceDate,
                                         @RequestParam(defaultValue = "false") boolean dryRun,
                                         @RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        Project p = access.writable(projectId, "EVENT_EDIT");
        Event e = ops.find(p, eventId);
        Concurrency.check(req, views.ext(e).revision, () -> views.event(e));
        Event out = ops.update(p, e, new Patch(body), scope, occurrence(occurrenceDate));
        return DryRun.finish(dryRun, 200, views.event(out));
    }

    @DeleteMapping("/projects/{projectId}/events/{eventId}")
    @RequireScope("events:write")
    public ResponseEntity<Object> delete(@PathVariable String projectId, @PathVariable String eventId,
                                         @RequestParam(required = false) String scope, @RequestParam(required = false) String occurrenceDate,
                                         @RequestParam(defaultValue = "false") boolean dryRun, HttpServletRequest req) {
        Project p = access.writable(projectId, "EVENT_DELETE");
        Event e = ops.find(p, eventId);
        Concurrency.check(req, views.ext(e).revision, () -> views.event(e));
        Map<String, Object> view = views.event(e);
        ops.delete(p, e, scope, occurrence(occurrenceDate));
        return DryRun.finish(dryRun, 204, dryRun ? J.obj("wouldDelete", view) : null);
    }

    @PostMapping("/projects/{projectId}/events/{eventId}/rsvp")
    @RequireScope("events:write")
    public Map<String, Object> rsvp(@PathVariable String projectId, @PathVariable String eventId, @RequestBody(required = false) JsonNode body) {
        Project p = access.writable(projectId, "PROJECT_VIEW");
        Event e = ops.find(p, eventId);
        String response = new Patch(body).oneOf("response", "ACCEPTED", "DECLINED", "TENTATIVE");
        if (response == null) throw ApiException.invalid("response", "required", "is required");
        ProjectMember me = access.member(p);
        EventAttendee a = attendees.findByEventId(e.getId()).stream().filter(x -> x.memberId.equals(me.getId())).findFirst().orElseGet(() -> {
            EventAttendee n = new EventAttendee();
            n.eventId = e.getId();
            n.memberId = me.getId();
            return n;
        });
        String before = a.response;
        a.response = response;
        attendees.save(a);
        Diff d = new Diff();
        d.put("response", before, response);
        activity.event("event.rsvp").project(p.getWorkGroup().getId(), p.getId())
                .subject("EVENT", eventId, views.ext(e).title != null ? views.ext(e).title : e.getText()).changes(d).save();
        return J.obj("eventId", eventId, "memberId", Ids.enc(Ids.MEMBER, me.getId()), "response", response, "rsvps", views.rsvps(e));
    }

    // ---------- ICS feeds ----------

    @GetMapping(value = "/projects/{projectId}/calendar.ics", produces = "text/calendar")
    @RequireScope("public")
    public ResponseEntity<String> ics(@PathVariable String projectId, @RequestParam(required = false) String token) {
        Project p;
        if (token != null) {
            CalendarFeed feed = feeds.findByToken(Hashing.sha256(token)).orElseThrow(() -> new ApiException(401, "invalid_token", "Unknown calendar feed token"));
            Long id = Ids.dec(Ids.PROJECT, projectId);
            List<String> allowed = J.csv(feed.projectIds);
            if (!allowed.isEmpty() && !allowed.contains(Ids.enc(Ids.PROJECT, id))) throw ApiException.notFound("Project");
            p = projects.findById(id).orElseThrow(() -> ApiException.notFound("Project"));
            boolean member = p.getWorkGroup().isLeader(feed.userId) || p.getMembers().stream().anyMatch(m -> m.getUser().getId().equals(feed.userId));
            if (!member) throw ApiException.notFound("Project");
        } else {
            ApiContext c = ApiContext.current();
            if (c == null) throw new ApiException(401, "unauthenticated", "Pass a feed token (?token=) or an Authorization header");
            c.requireScope("events:read");
            p = access.project(projectId, "PROJECT_VIEW");
        }
        List<Task> dated = p.getTasks().stream().filter(t -> t.getEndDate() != null && !views.ext(t).archived).toList();
        String body = Ics.calendar(p.getName(), p.getEvents(), views, dated);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/calendar; charset=utf-8"))
                .header("Cache-Control", "private, max-age=300").body(body);
    }

    @PostMapping("/me/calendar-feeds")
    @RequireScope("events:read")
    public ResponseEntity<Object> createFeed(@RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        Patch b = new Patch(body);
        List<Long> ids = b.ids("projectIds", Ids.PROJECT);
        List<Project> list = new ArrayList<>();
        if (ids != null) for (Long id : ids) list.add(access.projectById(id, "PROJECT_VIEW"));
        CalendarFeed f = new CalendarFeed();
        f.userId = access.ctx().userId;
        String token = Hashing.randomToken(40);
        f.token = Hashing.sha256(token);
        f.projectIds = ids == null || ids.isEmpty() ? null : J.joinCsv(ids.stream().map(id -> Ids.enc(Ids.PROJECT, id)).toList());
        feeds.save(f);
        if (list.isEmpty()) {
            list = projects.findAll().stream().filter(access::canSee).toList();
        }
        List<Object> urls = list.stream().map(pr -> (Object) J.obj("projectId", Ids.enc(Ids.PROJECT, pr.getId()), "name", pr.getName(),
                "url", "/api/v1/projects/" + Ids.enc(Ids.PROJECT, pr.getId()) + "/calendar.ics?token=" + token)).toList();
        return ResponseEntity.status(201).body(J.obj("id", Ids.enc(Ids.FEED, f.id), "token", token, "feeds", urls,
                "note", "Keep the token secret; anyone with it can read these calendars. Prefix the urls with your OurKanban host."));
    }

    @DeleteMapping("/me/calendar-feeds/{feedId}")
    @RequireScope("events:read")
    public ResponseEntity<Void> deleteFeed(@PathVariable String feedId) {
        CalendarFeed f = feeds.findById(Ids.dec(Ids.FEED, feedId)).filter(x -> x.userId.equals(access.ctx().userId))
                .orElseThrow(() -> ApiException.notFound("Calendar feed"));
        feeds.delete(f);
        return ResponseEntity.noContent().build();
    }
}
