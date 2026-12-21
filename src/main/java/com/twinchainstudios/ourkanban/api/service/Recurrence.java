package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiException;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * The RFC 5545 RRULE subset the API supports: FREQ (DAILY, WEEKLY, MONTHLY, YEARLY),
 * INTERVAL, COUNT, UNTIL and BYDAY (weekly rules).
 */
public final class Recurrence {
    private Recurrence() {}

    record Rule(String freq, int interval, Integer count, Instant until, Set<DayOfWeek> byDay) {}

    public static void validate(String rrule) {
        if (rrule != null) parse(rrule);
    }

    static Rule parse(String rrule) {
        String freq = null;
        int interval = 1;
        Integer count = null;
        Instant until = null;
        Set<DayOfWeek> byDay = new TreeSet<>();
        String body = rrule.startsWith("RRULE:") ? rrule.substring(6) : rrule;
        for (String part : body.split(";")) {
            String[] kv = part.split("=", 2);
            if (kv.length != 2) throw bad();
            switch (kv[0].toUpperCase()) {
                case "FREQ" -> {
                    freq = kv[1].toUpperCase();
                    if (!Set.of("DAILY", "WEEKLY", "MONTHLY", "YEARLY").contains(freq)) throw bad();
                }
                case "INTERVAL" -> interval = positive(kv[1]);
                case "COUNT" -> count = positive(kv[1]);
                case "UNTIL" -> until = parseUntil(kv[1]);
                case "BYDAY" -> {
                    for (String d : kv[1].split(",")) byDay.add(day(d));
                }
                case "WKST" -> { }
                default -> throw bad();
            }
        }
        if (freq == null) throw bad();
        return new Rule(freq, interval, count, until, byDay);
    }

    private static int positive(String s) {
        try {
            int v = Integer.parseInt(s);
            if (v < 1 || v > 1000) throw bad();
            return v;
        } catch (NumberFormatException e) {
            throw bad();
        }
    }

    private static Instant parseUntil(String s) {
        try {
            if (s.length() == 8) return LocalDate.parse(s, java.time.format.DateTimeFormatter.BASIC_ISO_DATE).atTime(23, 59, 59).toInstant(ZoneOffset.UTC);
            return LocalDateTime.parse(s.replace("Z", ""), java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")).toInstant(ZoneOffset.UTC);
        } catch (Exception e) {
            throw bad();
        }
    }

    private static DayOfWeek day(String d) {
        return switch (d.trim().toUpperCase()) {
            case "MO" -> DayOfWeek.MONDAY;
            case "TU" -> DayOfWeek.TUESDAY;
            case "WE" -> DayOfWeek.WEDNESDAY;
            case "TH" -> DayOfWeek.THURSDAY;
            case "FR" -> DayOfWeek.FRIDAY;
            case "SA" -> DayOfWeek.SATURDAY;
            case "SU" -> DayOfWeek.SUNDAY;
            default -> throw bad();
        };
    }

    private static ApiException bad() {
        return ApiException.invalid("recurrence", "format", "must be an RRULE like FREQ=WEEKLY;BYDAY=MO,WE (FREQ, INTERVAL, COUNT, UNTIL, BYDAY)");
    }

    /** Occurrence start times within [from, to), skipping exception dates (YYYY-MM-DD). */
    public static List<Instant> occurrences(Instant start, String rrule, Set<String> exdates, Instant from, Instant to) {
        List<Instant> out = new ArrayList<>();
        if (rrule == null) {
            if (!start.isBefore(from) && start.isBefore(to)) out.add(start);
            return out;
        }
        Rule r = parse(rrule);
        ZonedDateTime cur = start.atZone(ZoneOffset.UTC);
        int produced = 0;
        for (int guard = 0; guard < 5000; guard++) {
            List<ZonedDateTime> batch = new ArrayList<>();
            if (r.freq().equals("WEEKLY") && !r.byDay().isEmpty()) {
                ZonedDateTime weekStart = cur.with(DayOfWeek.MONDAY);
                for (DayOfWeek d : r.byDay()) {
                    ZonedDateTime c = weekStart.with(d);
                    if (!c.isBefore(start.atZone(ZoneOffset.UTC))) batch.add(c);
                }
            } else {
                batch.add(cur);
            }
            for (ZonedDateTime c : batch) {
                Instant i = c.toInstant();
                if (r.until() != null && i.isAfter(r.until())) return out;
                if (r.count() != null && produced >= r.count()) return out;
                produced++;
                if (i.isBefore(to) && !i.isBefore(from) && !exdates.contains(c.toLocalDate().toString())) out.add(i);
                if (!i.isBefore(to)) return out;
            }
            cur = switch (r.freq()) {
                case "DAILY" -> cur.plusDays(r.interval());
                case "WEEKLY" -> cur.plusWeeks(r.interval());
                case "MONTHLY" -> cur.plusMonths(r.interval());
                default -> cur.plusYears(r.interval());
            };
            if (cur.toInstant().isAfter(to.plus(7, ChronoUnit.DAYS))) return out;
        }
        return out;
    }

    /** The rule cut so the series ends the day before {@code date}. */
    public static String endBefore(String rrule, LocalDate date) {
        String until = date.minusDays(1).format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
        List<String> parts = new ArrayList<>();
        for (String p : rrule.split(";")) {
            String k = p.split("=", 2)[0].toUpperCase();
            if (!k.equals("UNTIL") && !k.equals("COUNT")) parts.add(p);
        }
        parts.add("UNTIL=" + until);
        return String.join(";", parts);
    }
}
