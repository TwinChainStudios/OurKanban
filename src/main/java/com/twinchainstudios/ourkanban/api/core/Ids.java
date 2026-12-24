package com.twinchainstudios.ourkanban.api.core;

/**
 * Public ids are opaque prefixed strings ("prj_42"). Internally they map to the database
 * longs, but clients must never rely on that.
 */
public final class Ids {
    private Ids() {}

    public static final String USER = "usr", WORKGROUP = "wg", PROJECT = "prj", COLUMN = "col", TASK = "tsk",
            EVENT = "evt", MEMBER = "mem", ROLE = "rol", LABEL = "lbl", COMMENT = "cmt", BLACKBOARD = "bb",
            ELEMENT = "el", FILE = "fil", WEBHOOK = "whk", KEY = "key", ACTIVITY = "act", JOB = "job",
            NOTIFICATION = "ntf", INVITATION = "inv", CHECKLIST = "chk", ATTACHMENT = "att", DELIVERY = "dlv",
            ANNOUNCEMENT = "ann", TEMPLATE = "tpl", GRANT = "gnt", SESSION = "ses", FEED = "feed", THEME = "thm", DRAWER = "drw";

    public static String enc(String prefix, Long id) {
        return id == null ? null : prefix + "_" + id;
    }

    /** Parses "prj_42". Anything else is reported as a 404 of that kind of object. */
    public static Long dec(String prefix, String raw) {
        Long id = tryDec(prefix, raw);
        if (id == null) throw ApiException.notFound(label(prefix));
        return id;
    }

    public static Long tryDec(String prefix, String raw) {
        if (raw == null || !raw.startsWith(prefix + "_")) return null;
        try {
            return Long.parseLong(raw.substring(prefix.length() + 1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String label(String prefix) {
        return switch (prefix) {
            case USER -> "User";
            case WORKGROUP -> "Working group";
            case PROJECT -> "Project";
            case COLUMN -> "Column";
            case DRAWER -> "Drawer";
            case TASK -> "Task";
            case EVENT -> "Event";
            case MEMBER -> "Member";
            case ROLE -> "Role";
            case LABEL -> "Label";
            case COMMENT -> "Comment";
            case BLACKBOARD -> "Blackboard";
            case ELEMENT -> "Element";
            case FILE -> "File";
            case WEBHOOK -> "Webhook";
            case KEY -> "API key";
            case ACTIVITY -> "Activity entry";
            case JOB -> "Job";
            case NOTIFICATION -> "Notification";
            case INVITATION -> "Invitation";
            case CHECKLIST -> "Checklist item";
            case ATTACHMENT -> "Attachment";
            case DELIVERY -> "Delivery";
            case ANNOUNCEMENT -> "Announcement";
            case TEMPLATE -> "Template";
            case THEME -> "Theme";
            case GRANT -> "Grant";
            default -> "Object";
        };
    }
}
