package com.twinchainstudios.ourkanban.api.transfer;

import com.twinchainstudios.ourkanban.api.core.ApiException;
import com.twinchainstudios.ourkanban.api.core.J;
import com.twinchainstudios.ourkanban.api.service.Csv;

import java.time.format.DateTimeFormatter;
import java.util.*;

/** Reads what other apps export as if it were a {@link ProjectFile}. */
final class ForeignFormats {
    private ForeignFormats() {}

    @SuppressWarnings("unchecked")
    static ProjectFile trello(Map<String, Object> board) {
        if (!(board.get("lists") instanceof List<?>)) throw ApiException.invalid("fileId", "format", "is not a Trello board export (JSON)");
        List<Object> cols = new ArrayList<>();
        for (Map<String, Object> l : (List<Map<String, Object>>) board.get("lists")) {
            if (Boolean.TRUE.equals(l.get("closed"))) continue;
            cols.add(J.obj("id", "trello:" + l.get("id"), "name", l.get("name")));
        }
        List<Object> lbls = new ArrayList<>();
        Map<String, String> trelloColors = Map.of("green", "#22c55e", "yellow", "#eab308", "orange", "#f97316", "red", "#ef4444", "purple", "#8b5cf6", "blue", "#3b82f6");
        for (Map<String, Object> l : (List<Map<String, Object>>) board.getOrDefault("labels", List.of())) {
            String n = Objects.toString(l.get("name"), "");
            lbls.add(J.obj("id", "trello:" + l.get("id"), "name", n.isBlank() ? Objects.toString(l.get("color"), "label") : n,
                    "color", trelloColors.getOrDefault(Objects.toString(l.get("color"), ""), "#a3a3a3")));
        }
        Map<String, List<Map<String, Object>>> checks = new HashMap<>();
        for (Map<String, Object> c : (List<Map<String, Object>>) board.getOrDefault("checklists", List.of())) {
            for (Map<String, Object> item : (List<Map<String, Object>>) c.getOrDefault("checkItems", List.of())) {
                checks.computeIfAbsent((String) c.get("idCard"), k -> new ArrayList<>())
                        .add(J.obj("text", item.get("name"), "done", "complete".equals(item.get("state"))));
            }
        }
        List<Map<String, Object>> tasks = new ArrayList<>();
        for (Map<String, Object> card : (List<Map<String, Object>>) board.getOrDefault("cards", List.of())) {
            if (Boolean.TRUE.equals(card.get("closed"))) continue;
            tasks.add(J.obj("title", card.get("name"), "description", card.get("desc"), "columnId", "trello:" + card.get("idList"),
                    "endDate", card.get("due"), "labelIds", ((List<String>) card.getOrDefault("idLabels", List.of())).stream().map(x -> "trello:" + x).toList(),
                    "checklistItems", checks.getOrDefault((String) card.get("id"), List.of())));
        }
        return ProjectFile.of(J.obj("project", J.obj("name", Objects.toString(board.get("name"), "Trello import")),
                "columns", cols, "labels", lbls, "tasks", tasks));
    }

    /** @param mapping header of the column each field is in, when they are not the usual ones */
    static ProjectFile csv(String text, boolean jira, Map<String, Object> mapping) {
        List<List<String>> rows = Csv.parse(text);
        if (rows.size() < 2) throw ApiException.invalid("fileId", "format", "must be a CSV file with a header row and at least one task");
        List<String> header = rows.get(0).stream().map(String::trim).toList();
        Map<String, String> defaults = jira
                ? Map.of("title", "Summary", "description", "Description", "column", "Status", "priority", "Priority", "endDate", "Due date", "labels", "Labels")
                : Map.of("title", "title", "description", "description", "column", "column", "priority", "priority", "startDate", "startDate", "endDate", "endDate", "labels", "labels");
        Map<String, Integer> idx = new HashMap<>();
        for (String field : List.of("title", "description", "column", "priority", "startDate", "endDate", "labels")) {
            String headerName = mapping != null && mapping.get(field) instanceof String s ? s : defaults.get(field);
            if (headerName == null) continue;
            for (int i = 0; i < header.size(); i++) if (header.get(i).equalsIgnoreCase(headerName)) idx.put(field, i);
        }
        if (!idx.containsKey("title")) throw ApiException.invalid("mapping", "missing_title", "could not find the title column; set mapping.title to its header");
        LinkedHashSet<String> colNames = new LinkedHashSet<>();
        LinkedHashSet<String> labelNames = new LinkedHashSet<>();
        List<Map<String, Object>> tasks = new ArrayList<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            String title = get(row, idx.get("title"));
            if (title == null || title.isBlank()) continue;
            String col = Optional.ofNullable(get(row, idx.get("column"))).filter(s -> !s.isBlank()).orElse("To do");
            colNames.add(col);
            List<String> lbl = Optional.ofNullable(get(row, idx.get("labels"))).map(s -> Arrays.stream(s.split("[;,\\s]+")).filter(x -> !x.isBlank()).toList()).orElse(List.of());
            labelNames.addAll(lbl);
            tasks.add(J.obj("title", title,
                    "description", get(row, idx.get("description")), "columnId", "name:" + col,
                    "priority", priority(get(row, idx.get("priority"))), "startDate", date(get(row, idx.get("startDate"))),
                    "endDate", date(get(row, idx.get("endDate"))), "labelIds", lbl.stream().map(x -> "name:" + x).toList()));
        }
        List<Object> cols = colNames.stream().map(n -> (Object) J.obj("id", "name:" + n, "name", n)).toList();
        List<Object> lbls = labelNames.stream().map(n -> (Object) J.obj("id", "name:" + n, "name", n, "color", "#a3a3a3")).toList();
        return ProjectFile.of(J.obj("project", J.obj("name", jira ? "Jira import" : "CSV import"),
                "columns", cols, "labels", lbls, "tasks", tasks));
    }

    private static String get(List<String> row, Integer i) {
        return i == null || i >= row.size() ? null : row.get(i).trim();
    }

    private static String priority(String s) {
        if (s == null) return null;
        return switch (s.trim().toLowerCase()) {
            case "highest", "critical", "blocker", "urgent" -> "CRITICAL";
            case "high", "major" -> "HIGH";
            case "low", "lowest", "minor", "trivial" -> "LOW";
            case "medium", "normal" -> "MEDIUM";
            default -> null;
        };
    }

    private static String date(String s) {
        if (s == null || s.isBlank()) return null;
        String t = s.trim();
        if (t.matches("\\d{4}-\\d{2}-\\d{2}.*")) return t.substring(0, 10);
        for (String pattern : List.of("dd/MMM/yy", "d/MMM/yy", "dd/MM/yyyy", "MM/dd/yyyy", "d/M/yyyy")) {
            try {
                return java.time.LocalDate.parse(t.split(" ")[0], DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)).toString();
            } catch (Exception ignored) {
                // try the next format
            }
        }
        return null;
    }
}
