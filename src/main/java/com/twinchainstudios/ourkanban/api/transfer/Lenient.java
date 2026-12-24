package com.twinchainstudios.ourkanban.api.transfer;

import com.twinchainstudios.ourkanban.service.domain.LinkPreviewService;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

/** Turns values from a file nobody has checked into ones safe to store. What makes no sense becomes null. */
final class Lenient {
    private Lenient() {}

    private static final Instant EARLIEST = Instant.parse("1970-01-02T00:00:00Z");
    private static final Instant LATEST = Instant.parse("2200-01-01T00:00:00Z");

    /** Null when blank; cut to what the column holds. */
    static String text(String s, int max) {
        if (s == null || s.isBlank()) return null;
        String t = s.replace("\u0000", "");
        if (t.length() <= max) return t;
        // Never half of a character made of two (an emoji).
        return t.substring(0, Character.isHighSurrogate(t.charAt(max - 1)) ? max - 1 : max);
    }

    static String text(String s, int max, String fallback) {
        String t = text(s, max);
        return t == null ? fallback : t.trim();
    }

    /** Colours end up in style attributes, so only plain hex ones are kept. */
    static String color(String s) {
        return s != null && s.matches("#[0-9a-fA-F]{6}") ? s : null;
    }

    /** Only http(s) links: others, such as javascript:, would run in the page. */
    static String url(String s, int max) {
        if (s == null || s.length() > max) return null;
        try {
            String url = LinkPreviewService.parseWebUrl(s).toString();
            return url.length() > max ? null : url;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static LocalDate date(String s) {
        if (s == null || s.length() < 10) return null;
        try {
            LocalDate d = LocalDate.parse(s.substring(0, 10));
            return d.getYear() < 1900 || d.getYear() > 2200 ? null : d;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static Instant instant(String s) {
        if (s == null) return null;
        try {
            Instant i = s.length() == 10 ? LocalDate.parse(s).atStartOfDay(java.time.ZoneOffset.UTC).toInstant() : OffsetDateTime.parse(s).toInstant();
            return i.isBefore(EARLIEST) || i.isAfter(LATEST) ? null : i;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** For dates that say when something happened. */
    static Instant past(String s) {
        Instant i = instant(s);
        return i == null || i.isAfter(Instant.now()) ? null : i;
    }

    static int between(Integer v, int min, int max, int fallback) {
        return v == null ? fallback : Math.max(min, Math.min(max, v));
    }
}
