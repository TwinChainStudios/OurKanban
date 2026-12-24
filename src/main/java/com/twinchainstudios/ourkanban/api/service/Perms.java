package com.twinchainstudios.ourkanban.api.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Project permission codes. The first block already existed in the app. */
public final class Perms {
    private Perms() {}

    public static final Map<String, String> CATALOG = new LinkedHashMap<>();

    static {
        CATALOG.put("PROJECT_VIEW", "View the project and everything in it");
        CATALOG.put("PROJECT_EDIT", "Edit project settings, custom fields and templates");
        CATALOG.put("PROJECT_DELETE", "Delete, move or archive the project");
        CATALOG.put("TASK_CREATE", "Create tasks");
        CATALOG.put("TASK_EDIT", "Edit and move tasks, checklists, attachments and dependencies");
        CATALOG.put("TASK_DELETE", "Delete and restore tasks");
        CATALOG.put("COLUMN_MANAGE", "Create, edit, reorder and delete columns and drawers");
        CATALOG.put("LABEL_MANAGE", "Create, edit and delete labels");
        CATALOG.put("COMMENT_CREATE", "Comment on tasks and react to comments");
        CATALOG.put("EVENT_CREATE", "Create calendar events");
        CATALOG.put("EVENT_EDIT", "Edit calendar events");
        CATALOG.put("EVENT_DELETE", "Delete calendar events");
        CATALOG.put("BLACKBOARD_EDIT", "Edit the blackboard");
        CATALOG.put("THEME_MANAGE", "Upload themes and choose the one the project shows");
        CATALOG.put("MEMBER_ADD", "Add working-group users to the project");
        CATALOG.put("MEMBER_EDIT", "Change other members' display names and roles");
        CATALOG.put("MEMBER_REMOVE", "Remove members from the project");
        CATALOG.put("ROLE_MANAGE", "Create, edit and delete roles");
        CATALOG.put("ANNOUNCEMENT_CREATE", "Send announcements");
        CATALOG.put("ACTIVITY_VIEW", "Read the activity log");
        CATALOG.put("WEBHOOK_MANAGE", "Receive this project's events in webhooks");
    }

    public static final Set<String> ALL = Set.copyOf(CATALOG.keySet());

    /** What a member without explicit roles can do: the app's behaviour before roles existed. */
    public static final Set<String> DEFAULT_MEMBER = Set.of(
            "PROJECT_VIEW", "TASK_CREATE", "TASK_EDIT", "TASK_DELETE", "COLUMN_MANAGE", "LABEL_MANAGE",
            "COMMENT_CREATE", "EVENT_CREATE", "EVENT_EDIT", "EVENT_DELETE", "BLACKBOARD_EDIT", "THEME_MANAGE", "ACTIVITY_VIEW",
            "WEBHOOK_MANAGE");

    public static final Set<String> VIEWER = Set.of("PROJECT_VIEW", "COMMENT_CREATE", "ACTIVITY_VIEW");

    /** Roles every project gets the first time its roles are listed. */
    public static final Map<String, Set<String>> SYSTEM_ROLES = Map.of(
            "Admin", ALL,
            "Member", DEFAULT_MEMBER,
            "Viewer", VIEWER);
}
