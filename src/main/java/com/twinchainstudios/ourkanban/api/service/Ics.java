package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.model.EventExt;
import com.twinchainstudios.ourkanban.model.domain.Event;
import com.twinchainstudios.ourkanban.model.domain.Task;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collection;

/** iCalendar (RFC 5545) output for exports and subscribable feeds. */
public final class Ics {
    private Ics() {}

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    public static String calendar(String name, Collection<Event> events, Views views, Collection<Task> tasks) {
        StringBuilder sb = new StringBuilder();
        line(sb, "BEGIN:VCALENDAR");
        line(sb, "VERSION:2.0");
        line(sb, "PRODID:-//OurKanban//API v1//EN");
        line(sb, "X-WR-CALNAME:" + esc(name));
        String now = STAMP.format(Instant.now());
        for (Event e : events) {
            EventExt x = views.ext(e);
            Instant start = Views.utc(e.getDate());
            line(sb, "BEGIN:VEVENT");
            line(sb, "UID:evt_" + e.getId() + "@ourkanban");
            line(sb, "DTSTAMP:" + now);
            if (x.allDay) {
                line(sb, "DTSTART;VALUE=DATE:" + DAY.format(start.atZone(ZoneOffset.UTC)));
            } else {
                line(sb, "DTSTART:" + STAMP.format(start));
                if (x.endsAt != null) line(sb, "DTEND:" + STAMP.format(x.endsAt));
            }
            line(sb, "SUMMARY:" + esc(x.title != null ? x.title : e.getText()));
            if (x.description != null) line(sb, "DESCRIPTION:" + esc(x.description));
            if (x.location != null) line(sb, "LOCATION:" + esc(x.location));
            if (x.recurrence != null) line(sb, "RRULE:" + x.recurrence.replaceFirst("^RRULE:", ""));
            if (x.exdates != null) {
                for (String d : x.exdates.split(",")) line(sb, "EXDATE;VALUE=DATE:" + d.replace("-", ""));
            }
            line(sb, "CATEGORIES:" + (e.getType() == null ? "MEETING" : e.getType().name().toUpperCase()));
            line(sb, "END:VEVENT");
        }
        if (tasks != null) {
            for (Task t : tasks) {
                if (t.getEndDate() == null) continue;
                line(sb, "BEGIN:VEVENT");
                line(sb, "UID:tsk_" + t.getId() + "@ourkanban");
                line(sb, "DTSTAMP:" + now);
                line(sb, "DTSTART;VALUE=DATE:" + DAY.format(t.getEndDate()));
                line(sb, "SUMMARY:" + esc("Due: " + t.getTitle()));
                line(sb, "CATEGORIES:TASK");
                line(sb, "END:VEVENT");
            }
        }
        line(sb, "END:VCALENDAR");
        return sb.toString();
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r", "").replace("\n", "\\n");
    }

    /** Folds lines at 75 octets as the RFC requires. */
    private static void line(StringBuilder sb, String l) {
        while (l.length() > 74) {
            sb.append(l, 0, 74).append("\r\n ");
            l = l.substring(74);
        }
        sb.append(l).append("\r\n");
    }
}
