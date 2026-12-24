package com.twinchainstudios.ourkanban.api.transfer;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.twinchainstudios.ourkanban.api.core.ApiException;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * A project as it is written in an export file. The file may come from anyone: nothing here has
 * been checked beyond its shape, and any value may be missing. {@link ProjectImporter} decides
 * what is acceptable. Ids only mean something inside the file.
 */
public record ProjectFile(String format, Info project, List<Column> columns, List<Drawer> drawers, List<Tag> labels, List<Person> members,
                          List<TaskItem> tasks, List<EventItem> events, List<Board> blackboards, Board blackboard,
                          List<Notice> announcements, List<ThemeItem> themes) {

    public static final String FORMAT = "ourkanban/v2";
    /** v1 had no files, reactions or watchers, and at first only one "blackboard". */
    private static final Set<String> READABLE = Set.of("ourkanban/v1", FORMAT);

    public record Info(String name, String description, String color, Structure structure) {}
    public record Structure(List<RoleItem> roles, List<Map<String, Object>> customFields, Map<String, Object> settings) {}
    public record RoleItem(String name, List<String> permissions) {}
    public record Column(String id, String name, String color, Integer wipLimit, Boolean isDone) {}
    public record Drawer(String id, String name, String startDate, String endDate) {}
    public record Tag(String id, String name, String color) {}
    public record Person(String id, String displayName, String username, Account user) {
        public record Account(String username) {}

        /** Null for someone who was already a temporary name. */
        public String account() {
            return username != null ? username : user == null ? null : user.username();
        }
    }
    public record TaskItem(String id, Long number, String columnId, String drawerId, Double position, String title, String description, String priority,
                           String startDate, String endDate, List<String> assigneeIds, String authorId, List<String> labelIds,
                           Double estimate, List<String> blockedBy, Map<String, Object> customFields, String completedAt,
                           Boolean archived, String createdAt, String updatedAt, List<CheckItem> checklistItems,
                           List<CommentItem> comments, List<Link> attachments, List<String> watcherIds) {}
    public record CheckItem(String text, Boolean done, String assigneeId) {}
    public record CommentItem(String id, String authorId, String body, List<String> mentions, String parentId,
                              Map<String, List<String>> reactions, String editedAt, String createdAt, String updatedAt) {}
    public record Link(String fileId, String url, String addedById, String createdAt) {}
    public record EventItem(String id, String type, String title, String description, String startsAt, String endsAt, Boolean allDay,
                            String location, String recurrence, List<String> exceptionDates, List<String> attendeeIds,
                            Map<String, String> rsvps, String authorId, List<String> linkedTaskIds, String createdAt, String updatedAt) {}
    public record Bounds(Integer minRow, Integer maxRow, Integer minCol, Integer maxCol) {}
    public record Board(String id, String name, Boolean main, Bounds bounds, List<Element> elements) {}
    public record Element(String attachmentType, Integer row, Integer col, Integer width, Integer height, String text,
                          String imageUrl, String imageFileId, String pdfFileId, WebLink link, Reference reference,
                          Integer shelfPosition, String creatorId, String createdAt) {}
    public record WebLink(String url) {}
    public record Reference(String type, String id) {}
    public record ThemeItem(String name, String description, String uploadedById, String createdAt, String packageFileId) {}
    public record Notice(String authorId, String text, String createdAt) {}

    /** Lists and their items are never null after this. */
    public ProjectFile {
        columns = clean(columns);
        drawers = clean(drawers);
        labels = clean(labels);
        members = clean(members);
        tasks = clean(tasks);
        events = clean(events);
        blackboards = blackboards == null && blackboard != null ? List.of(blackboard) : clean(blackboards);
        blackboard = null;
        announcements = clean(announcements);
        themes = clean(themes);
    }

    static <T> List<T> clean(List<T> list) {
        return list == null ? List.of() : list.stream().filter(Objects::nonNull).toList();
    }

    // ---------- reading ----------

    /** A file that came inside the export, already decoded to disk. */
    public record Embedded(String name, String mimeType, Path path) {}

    private static final int MAX_FILES = 5_000;
    /** Far more than a real project has, but few enough to hold in memory. Embedded files are one token each. */
    private static final long MAX_TOKENS = 3_000_000;
    private static final ObjectMapper MAPPER = JsonMapper.builder(JsonFactory.builder()
                    .streamReadConstraints(StreamReadConstraints.builder().maxTokenCount(MAX_TOKENS).build()).build())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false).build();

    /** Reads an export without its embedded files. */
    public static ProjectFile read(Path json) {
        return read(json, null, new HashMap<>());
    }

    /**
     * Reads an export, decoding its embedded files into {@code dir}, or skipping them when it is
     * null. They are the bulk of an export, so they go straight from one disk file to the others.
     */
    public static ProjectFile read(Path json, Path dir, Map<String, Embedded> files) {
        try (JsonParser in = MAPPER.getFactory().createParser(json.toFile())) {
            if (in.nextToken() != JsonToken.START_OBJECT) throw notAnExport();
            ObjectNode rest = MAPPER.createObjectNode();
            while (in.nextToken() == JsonToken.FIELD_NAME) {
                String section = in.currentName();
                JsonToken value = in.nextToken();
                if (section.equals("files") && value == JsonToken.START_ARRAY) {
                    while (in.nextToken() != JsonToken.END_ARRAY) readFile(in, dir, files);
                } else if (section.equals("activity")) {
                    in.skipChildren(); // a record of what happened there, not something to repeat here
                } else {
                    rest.set(section, in.readValueAsTree());
                }
            }
            if (!READABLE.contains(rest.path("format").asText())) throw notAnExport();
            return of(rest);
        } catch (JsonProcessingException e) {
            throw invalid(e);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read the export", e);
        }
    }

    /** From JSON-shaped maps, as the Trello and CSV readers build. */
    public static ProjectFile of(Map<String, Object> data) {
        try {
            return of(MAPPER.<JsonNode>valueToTree(data));
        } catch (JsonProcessingException e) {
            throw invalid(e);
        }
    }

    private static ProjectFile of(JsonNode data) throws JsonProcessingException {
        return MAPPER.treeToValue(data, ProjectFile.class);
    }

    private static void readFile(JsonParser in, Path dir, Map<String, Embedded> files) throws IOException {
        if (in.currentToken() != JsonToken.START_OBJECT) {
            in.skipChildren();
            return;
        }
        String id = null, name = null, mimeType = null;
        Path path = null;
        while (in.nextToken() == JsonToken.FIELD_NAME) {
            String field = in.currentName();
            JsonToken value = in.nextToken();
            if (value != JsonToken.VALUE_STRING) {
                in.skipChildren();
                continue;
            }
            switch (field) {
                case "id" -> id = in.getText();
                case "name" -> name = in.getText();
                case "mimeType" -> mimeType = in.getText();
                case "data" -> {
                    if (dir == null || path != null || files.size() >= MAX_FILES) continue;
                    path = Files.createTempFile(dir, "file", null);
                    try (OutputStream out = Files.newOutputStream(path)) {
                        in.readBinaryValue(out);
                    }
                }
                default -> { }
            }
        }
        if (id != null && path != null) files.put(id, new Embedded(name, mimeType, path));
    }

    private static ApiException notAnExport() {
        return ApiException.invalid("fileId", "format", "is not an OurKanban JSON export");
    }

    private static ApiException invalid(JsonProcessingException e) {
        String where = e instanceof JsonMappingException m && !m.getPath().isEmpty()
                ? " (at " + String.join(".", m.getPath().stream().map(r -> r.getFieldName() != null ? r.getFieldName() : "#" + r.getIndex()).toList()) + ")"
                : e.getLocation() == null || e.getLocation().getLineNr() < 0 ? "" : " (line " + e.getLocation().getLineNr() + ")";
        String message = where.length() > 200 ? "" : where;
        return ApiException.invalid("fileId", "format", "is damaged or has an unexpected value" + message);
    }
}
