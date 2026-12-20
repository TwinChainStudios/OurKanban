package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.EventRepository;
import com.twinchainstudios.ourkanban.repository.domain.TaskRepository;
import org.springframework.stereotype.Service;

import java.time.*;
import java.util.*;

/** Calendar event writes, including recurring-series edits and the trash. */
@Service
public class EventOps {

    private final EventRepository events;
    private final TaskRepository tasks;
    private final EventExtRepo eventExt;
    private final AttendeeRepo attendees;
    private final EventTaskLinkRepo links;
    private final TrashRepo trash;
    private final Views views;
    private final Access access;
    private final ActivityService activity;
    private final LiveSync live;
    private final Notifier notifier;

    public EventOps(EventRepository events, TaskRepository tasks, EventExtRepo eventExt, AttendeeRepo attendees,
                    EventTaskLinkRepo links, TrashRepo trash, Views views, Access access, ActivityService activity,
                    LiveSync live, Notifier notifier) {
        this.events = events;
        this.tasks = tasks;
        this.eventExt = eventExt;
        this.attendees = attendees;
        this.links = links;
        this.trash = trash;
        this.views = views;
        this.access = access;
        this.activity = activity;
        this.live = live;
        this.notifier = notifier;
    }

    public static EventType type(Patch b) {
        String s = b.str("type");
        if (s == null) return null;
        for (EventType t : EventType.values()) if (t.name().equalsIgnoreCase(s.trim())) return t;
        throw ApiException.invalid("type", "enum", "must be one of MEETING, MILESTONE, DEADLINE, REMINDER, OTHER");
    }

    public Event find(Project p, String eventId) {
        return events.findById(Ids.dec(Ids.EVENT, eventId)).filter(e -> e.getProject().getId().equals(p.getId()))
                .orElseThrow(() -> ApiException.notFound("Event"));
    }

    private static String label(Event e, EventExt x) {
        return x != null && x.title != null ? x.title : e.getText();
    }

    public Event create(Project p, Patch b) {
        String title = b.requireStr("title");
        if (title.length() > 500) throw ApiException.invalid("title", "too_long", "must be at most 500 characters");
        Instant starts = b.instant("startsAt");
        if (starts == null) throw ApiException.invalid("startsAt", "required", "is required");
        Event e = new Event();
        e.setProject(p);
        e.setAuthor(access.member(p));
        e.setText(title);
        e.setDate(LocalDateTime.ofInstant(starts, ZoneOffset.UTC));
        EventType t = type(b);
        e.setType(t == null ? EventType.Meeting : t);
        events.save(e);
        EventExt x = new EventExt();
        x.event = e;
        x.title = title;
        eventExt.save(x);
        applyDetails(p, e, x, b, new Diff());
        activity.event("event.created").project(p.getWorkGroup().getId(), p.getId())
                .subject("EVENT", Ids.enc(Ids.EVENT, e.getId()), title).save();
        live.event(e, "CREATED");
        return e;
    }

    private void applyDetails(Project p, Event e, EventExt x, Patch b, Diff d) {
        if (b.has("description")) { String v = b.str("description", 10000); d.put("description", x.description, v); x.description = v; }
        if (b.has("endsAt")) { Instant v = b.instant("endsAt"); d.put("endsAt", x.endsAt, v); x.endsAt = v; }
        if (b.has("allDay")) { boolean v = Boolean.TRUE.equals(b.bool("allDay")); d.put("allDay", x.allDay, v); x.allDay = v; }
        if (b.has("location")) { String v = b.str("location", 1000); d.put("location", x.location, v); x.location = v; }
        if (b.has("recurrence")) {
            String v = b.str("recurrence", 500);
            Recurrence.validate(v);
            d.put("recurrence", x.recurrence, v);
            x.recurrence = v;
        }
        Instant start = Views.utc(e.getDate());
        if (x.endsAt != null && x.endsAt.isBefore(start)) throw ApiException.invalid("endsAt", "before_start", "must not be before startsAt");
        if (b.has("attendeeIds")) {
            List<Long> ids = Optional.ofNullable(b.ids("attendeeIds", Ids.MEMBER)).orElse(List.of());
            Map<Long, String> previous = new HashMap<>();
            for (EventAttendee a : attendees.findByEventId(e.getId())) previous.put(a.memberId, a.response);
            attendees.deleteByEvent(e.getId());
            attendees.flush();
            for (Long id : new LinkedHashSet<>(ids)) {
                ProjectMember m = access.memberInProject(p, id, "attendeeIds");
                EventAttendee a = new EventAttendee();
                a.eventId = e.getId();
                a.memberId = id;
                a.response = previous.getOrDefault(id, "NEEDS_ACTION");
                attendees.save(a);
                if (!previous.containsKey(id)) {
                    notifier.notify(m.getUser().getId(), access.ctx().userId, "EVENT_INVITE", "You were invited to " + label(e, x),
                            null, p.getId(), "EVENT", Ids.enc(Ids.EVENT, e.getId()));
                }
            }
            d.put("attendeeIds", previous.keySet().stream().sorted().toList(), ids.stream().sorted().toList());
        }
        if (b.has("linkedTaskIds")) {
            List<Long> ids = Optional.ofNullable(b.ids("linkedTaskIds", Ids.TASK)).orElse(List.of());
            links.deleteByEvent(e.getId());
            links.flush();
            for (Long id : new LinkedHashSet<>(ids)) {
                tasks.findById(id).filter(t -> t.getProject().getId().equals(p.getId()))
                        .orElseThrow(() -> ApiException.invalid("linkedTaskIds", "not_found", "refers to a task that is not in this project"));
                EventTaskLink l = new EventTaskLink();
                l.eventId = e.getId();
                l.taskId = id;
                links.save(l);
            }
            d.put("linkedTaskIds", null, ids.size());
        }
        x.updatedAt = Instant.now();
    }

    /**
     * scope=all edits the whole series; scope=this splits one occurrence (occurrenceDate)
     * out as its own event; scope=following ends the series and starts a new one.
     */
    public Event update(Project p, Event e, Patch b, String scope, LocalDate occurrence) {
        EventExt x = views.ext(e);
        String sc = scope == null ? "all" : scope.toLowerCase();
        if (!sc.equals("all") && x.recurrence != null) {
            if (occurrence == null) throw ApiException.badRequest("occurrenceDate (YYYY-MM-DD) is required with scope=" + sc);
            Map<String, Object> copy = new LinkedHashMap<>(views.event(e));
            LocalTime time = e.getDate().toLocalTime();
            copy.put("startsAt", occurrence.atTime(time).toInstant(ZoneOffset.UTC).toString());
            if (x.endsAt != null) {
                Duration len = Duration.between(Views.utc(e.getDate()), x.endsAt);
                copy.put("endsAt", occurrence.atTime(time).toInstant(ZoneOffset.UTC).plus(len).toString());
            }
            if (sc.equals("this")) {
                copy.put("recurrence", null);
                x.exdates = J.joinCsv(append(J.csv(x.exdates), occurrence.toString()));
            } else if (sc.equals("following")) {
                x.recurrence = Recurrence.endBefore(x.recurrence, occurrence);
            } else {
                throw ApiException.badRequest("scope must be this, following or all");
            }
            b.raw().fieldNames().forEachRemaining(f -> copy.put(f, b.get(f).isNull() ? null : b.get(f).isTextual() ? b.get(f).asText() : views.readJson(b.get(f).toString())));
            copy.put("title", copy.get("title"));
            return create(p, Patch.of(copy));
        }
        Diff d = new Diff();
        if (b.has("title")) {
            String v = b.requireStr("title");
            if (v.length() > 500) throw ApiException.invalid("title", "too_long", "must be at most 500 characters");
            d.put("title", label(e, x), v);
            x.title = v;
            e.setText(v);
        }
        if (b.has("type")) { EventType v = type(b); d.put("type", e.getType(), v); e.setType(v == null ? EventType.Meeting : v); }
        if (b.has("startsAt")) {
            Instant v = b.instant("startsAt");
            if (v == null) throw ApiException.invalid("startsAt", "required", "cannot be null");
            d.put("startsAt", Views.utc(e.getDate()), v);
            e.setDate(LocalDateTime.ofInstant(v, ZoneOffset.UTC));
        }
        applyDetails(p, e, x, b, d);
        x.revision++;
        events.save(e);
        activity.event("event.updated").project(p.getWorkGroup().getId(), p.getId())
                .subject("EVENT", Ids.enc(Ids.EVENT, e.getId()), label(e, x)).changes(d).save();
        live.event(e, "UPDATED");
        return e;
    }

    private static List<String> append(List<String> l, String v) {
        List<String> out = new ArrayList<>(l);
        if (!out.contains(v)) out.add(v);
        return out;
    }

    public void delete(Project p, Event e, String scope, LocalDate occurrence) {
        EventExt x = views.ext(e);
        String sc = scope == null ? "all" : scope.toLowerCase();
        if (!sc.equals("all") && x.recurrence != null) {
            if (occurrence == null) throw ApiException.badRequest("occurrenceDate (YYYY-MM-DD) is required with scope=" + sc);
            if (sc.equals("this")) x.exdates = J.joinCsv(append(J.csv(x.exdates), occurrence.toString()));
            else if (sc.equals("following")) x.recurrence = Recurrence.endBefore(x.recurrence, occurrence);
            else throw ApiException.badRequest("scope must be this, following or all");
            x.revision++;
            activity.event("event.updated").project(p.getWorkGroup().getId(), p.getId())
                    .subject("EVENT", Ids.enc(Ids.EVENT, e.getId()), label(e, x))
                    .data(J.obj("removedOccurrences", sc, "occurrenceDate", occurrence.toString())).save();
            return;
        }
        TrashItem item = new TrashItem();
        item.projectId = p.getId();
        item.type = "EVENT";
        item.originalId = e.getId();
        item.label = label(e, x);
        item.snapshot = views.writeJson(views.event(e));
        item.deletedByUserId = access.ctx().userId;
        item.expiresAt = Instant.now().plusSeconds(30L * 24 * 3600);
        trash.save(item);
        live.event(e, "DELETE");
        activity.event("event.deleted").project(p.getWorkGroup().getId(), p.getId())
                .subject("EVENT", Ids.enc(Ids.EVENT, e.getId()), label(e, x)).save();
        p.getEvents().remove(e);
        attendees.deleteAll(attendees.findByEventId(e.getId()));
        links.deleteAll(links.findByEventIdIn(List.of(e.getId())));
        views.dropExt(com.twinchainstudios.ourkanban.api.model.EventExt.class, e.getId());
        events.delete(e);
        events.flush();
    }

    @SuppressWarnings("unchecked")
    public Event restore(Project p, TrashItem item) {
        Map<String, Object> snap = new LinkedHashMap<>((Map<String, Object>) views.readJson(item.snapshot));
        snap.remove("id");
        snap.put("attendeeIds", ((List<String>) snap.getOrDefault("attendeeIds", List.of())).stream()
                .filter(a -> access.ctx() != null && Ids.tryDec(Ids.MEMBER, a) != null).toList());
        snap.put("linkedTaskIds", ((List<String>) snap.getOrDefault("linkedTaskIds", List.of())).stream()
                .filter(t -> tasks.findById(Ids.tryDec(Ids.TASK, t)).isPresent()).toList());
        Event e;
        try {
            e = create(p, Patch.of(snap));
        } catch (ApiException ex) {
            snap.put("attendeeIds", List.of());
            e = create(p, Patch.of(snap));
        }
        trash.delete(item);
        activity.event("event.restored").project(p.getWorkGroup().getId(), p.getId())
                .subject("EVENT", Ids.enc(Ids.EVENT, e.getId()), item.label)
                .data(J.obj("restoredFromId", Ids.enc(Ids.EVENT, item.originalId))).save();
        return e;
    }
}
