package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.StoredFile;
import com.twinchainstudios.ourkanban.api.model.TrashItem;
import com.twinchainstudios.ourkanban.api.repo.StoredFileRepo;
import com.twinchainstudios.ourkanban.api.repo.TrashRepo;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard.LinkPreviewDto;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.BlackboardElementRepository;
import com.twinchainstudios.ourkanban.service.domain.BlackboardImageStorageService;
import com.twinchainstudios.ourkanban.service.domain.LinkPreviewService;
import com.twinchainstudios.ourkanban.service.domain.PdfStorageService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

/**
 * /blackboards/{blackboardId}/... addresses one board; /blackboard/... is a shortcut for the
 * project's main board. Elements are addressed by id alone, whatever board they are on.
 * Writes hold the project's blackboard lock (see BlackboardOps) and push live updates.
 */
@RestController("apiBlackboardController")
@RequestMapping("/v1")
@Transactional(isolation = Isolation.READ_COMMITTED)
public class BlackboardController {

    static final int DEFAULT_SIZE = 6;
    static final int MAX_SPAN = 200;

    private final Access access;
    private final Views views;
    private final BlackboardOps boards;
    private final LiveSync live;
    private final BlackboardElementRepository elements;
    private final StoredFileRepo files;
    private final FileStore fileStore;
    private final BlackboardImageStorageService images;
    private final PdfStorageService pdfs;
    private final LinkPreviewService previews;
    private final TrashRepo trash;
    private final ActivityService activity;

    public BlackboardController(Access access, Views views, BlackboardOps boards, LiveSync live, BlackboardElementRepository elements,
                                StoredFileRepo files, FileStore fileStore, BlackboardImageStorageService images,
                                PdfStorageService pdfs, LinkPreviewService previews, TrashRepo trash, ActivityService activity) {
        this.access = access;
        this.views = views;
        this.boards = boards;
        this.live = live;
        this.elements = elements;
        this.files = files;
        this.fileStore = fileStore;
        this.images = images;
        this.pdfs = pdfs;
        this.previews = previews;
        this.trash = trash;
        this.activity = activity;
    }

    /** The addressed board; null means the main one. */
    private Blackboard board(Project p, String blackboardId) {
        if (blackboardId == null) return boards.main(p);
        return boards.find(p, Ids.dec(Ids.BLACKBOARD, blackboardId)).orElseThrow(() -> ApiException.notFound("Blackboard"));
    }

    private Project locked(String projectId) {
        Project p = access.writable(projectId, "BLACKBOARD_EDIT");
        boards.lock(p);
        return p;
    }

    private BlackboardElement element(Project p, String elementId) {
        return elements.findInProject(Ids.dec(Ids.ELEMENT, elementId), p.getId())
                .orElseThrow(() -> ApiException.notFound("Element"));
    }

    private ActivityService.Builder log(String event, Project p, Blackboard b) {
        return activity.event(event).project(p.getWorkGroup().getId(), p.getId())
                .subject("BLACKBOARD", Ids.enc(Ids.BLACKBOARD, b.getId()), b.getName());
    }

    private ActivityService.Builder log(String event, Project p, BlackboardElement el) {
        String label = el.getTextContent() != null && !el.getTextContent().isBlank()
                ? (el.getTextContent().length() > 60 ? el.getTextContent().substring(0, 57) + "..." : el.getTextContent())
                : (el.getAttachmentType() == null ? "Element" : el.getAttachmentType().name().toLowerCase() + " element");
        return activity.event(event).project(p.getWorkGroup().getId(), p.getId()).subject("ELEMENT", Ids.enc(Ids.ELEMENT, el.getId()), label);
    }

    private Map<String, Object> full(Blackboard b) {
        Map<String, Object> m = views.blackboard(b);
        m.put("elements", b.getElements().stream().sorted(Comparator.comparing(BlackboardElement::getId)).map(views::element).toList());
        return m;
    }

    // ---------- boards ----------

    @GetMapping("/projects/{projectId}/blackboards")
    @RequireScope("blackboard:read")
    public Map<String, Object> listBoards(@PathVariable String projectId, HttpServletRequest req) {
        Project p = access.project(projectId, "PROJECT_VIEW");
        boards.main(p);
        Map<String, Comparator<Blackboard>> sorts = Map.of("name", Comparator.comparing(b -> b.getName().toLowerCase()));
        return ListQuery.of(req).page(p.getBlackboards(), sorts, views::blackboard);
    }

    private static String name(Patch b) {
        String name = b.str("name", Blackboard.MAX_NAME_LENGTH);
        if (name != null && name.isBlank()) throw ApiException.invalid("name", "blank", "must not be blank");
        return name;
    }

    @PostMapping("/projects/{projectId}/blackboards")
    @RequireScope("blackboard:write")
    public ResponseEntity<Object> createBoard(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = locked(projectId);
        Patch req = new Patch(body);
        Blackboard b = boards.create(p, name(req), access.ctx().userId);
        log("blackboard.created", p, b).save();
        if (Boolean.TRUE.equals(req.bool("main"))) makeMain(p, b);
        return ResponseEntity.status(201).body(views.blackboard(b));
    }

    private void makeMain(Project p, Blackboard b) {
        Blackboard before = p.getMainBlackboard();
        if (before.getId().equals(b.getId())) return;
        boards.makeMain(p, b);
        Diff d = new Diff();
        d.put("main", false, true);
        log("blackboard.updated", p, b).changes(d).data(J.obj("previousMainId", Ids.enc(Ids.BLACKBOARD, before.getId()))).save();
    }

    @PutMapping("/projects/{projectId}/blackboards/order")
    @RequireScope("blackboard:write")
    public Map<String, Object> reorderBoards(@PathVariable String projectId, @RequestBody(required = false) JsonNode body) {
        Project p = locked(projectId);
        boards.main(p);
        List<Long> before = p.getBlackboards().stream().map(Blackboard::getId).toList();
        List<Long> after = fullOrder(new Patch(body), "blackboardIds", Ids.BLACKBOARD, before, "every blackboard of the project");
        if (!before.equals(after)) {
            boards.reorder(p, after);
            Diff d = new Diff();
            d.put("blackboardIds", encoded(Ids.BLACKBOARD, before), encoded(Ids.BLACKBOARD, after));
            activity.event("blackboard.reordered").project(p.getWorkGroup().getId(), p.getId())
                    .subject("PROJECT", Ids.enc(Ids.PROJECT, p.getId()), p.getName()).changes(d).save();
        }
        return ListQuery.all(p.getBlackboards().stream().map(views::blackboard).toList());
    }

    @PutMapping("/projects/{projectId}/blackboards/{blackboardId}/shelf/order")
    @RequireScope("blackboard:write")
    public Map<String, Object> reorderShelf(@PathVariable String projectId, @PathVariable String blackboardId,
                                            @RequestBody(required = false) JsonNode body) {
        Project p = locked(projectId);
        Blackboard b = board(p, blackboardId);
        List<Long> before = BlackboardOps.shelf(b).stream().map(BlackboardElement::getId).toList();
        List<Long> after = fullOrder(new Patch(body), "elementIds", Ids.ELEMENT, before, "every staged element of the blackboard");
        if (!before.equals(after)) {
            boards.reorderShelf(b, after);
            Diff d = new Diff();
            d.put("shelf", encoded(Ids.ELEMENT, before), encoded(Ids.ELEMENT, after));
            log("blackboard.updated", p, b).changes(d).save();
        }
        return ListQuery.all(BlackboardOps.shelf(b).stream().map(views::element).toList());
    }

    private static List<Long> fullOrder(Patch body, String field, String prefix, List<Long> current, String what) {
        List<Long> ids = body.ids(field, prefix);
        if (ids == null) throw ApiException.invalid(field, "required", "is required");
        if (ids.size() != current.size() || !new HashSet<>(ids).equals(new HashSet<>(current))) {
            throw ApiException.invalid(field, "incomplete", "must list " + what + " exactly once");
        }
        return ids;
    }

    private static List<String> encoded(String prefix, List<Long> ids) {
        return ids.stream().map(id -> Ids.enc(prefix, id)).toList();
    }

    @GetMapping({"/projects/{projectId}/blackboard", "/projects/{projectId}/blackboards/{blackboardId}"})
    @RequireScope("blackboard:read")
    public Map<String, Object> get(@PathVariable String projectId, @PathVariable(required = false) String blackboardId) {
        return full(board(access.project(projectId, "PROJECT_VIEW"), blackboardId));
    }

    @GetMapping("/projects/{projectId}/blackboards/{blackboardId}/preview")
    @RequireScope("blackboard:read")
    public Map<String, Object> preview(@PathVariable String projectId, @PathVariable String blackboardId) {
        return views.blackboardPreview(board(access.project(projectId, "PROJECT_VIEW"), blackboardId));
    }

    @PatchMapping("/projects/{projectId}/blackboards/{blackboardId}")
    @RequireScope("blackboard:write")
    public Map<String, Object> updateBoard(@PathVariable String projectId, @PathVariable String blackboardId,
                                           @RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        Project p = locked(projectId);
        Blackboard b = board(p, blackboardId);
        Concurrency.check(req, b.getRevision(), () -> views.blackboard(b));
        Patch patch = new Patch(body);
        if (patch.has("name")) {
            String name = name(patch);
            if (name == null) throw ApiException.invalid("name", "blank", "must not be blank");
            Diff d = new Diff();
            d.put("name", b.getName(), name.trim());
            if (!d.isEmpty()) {
                boards.rename(b, name);
                log("blackboard.updated", p, b).changes(d).save();
            }
        }
        if (patch.has("main")) {
            if (Boolean.TRUE.equals(patch.bool("main"))) makeMain(p, b);
            else if (b.getId().equals(p.getMainBlackboard().getId())) {
                throw ApiException.invalid("main", "main_required", "a project always has a main blackboard; set main on another one instead");
            }
        }
        return views.blackboard(b);
    }

    @DeleteMapping("/projects/{projectId}/blackboards/{blackboardId}")
    @RequireScope("blackboard:write")
    public ResponseEntity<Object> deleteBoard(@PathVariable String projectId, @PathVariable String blackboardId,
                                              @RequestParam(defaultValue = "false") boolean dryRun) {
        Project p = locked(projectId);
        Blackboard b = board(p, blackboardId);
        Long me = access.ctx().userId;
        if (!me.equals(b.getCreatedByUserId()) && !p.getWorkGroup().isLeader(me) && !access.has(p, "PROJECT_EDIT")) {
            throw ApiException.forbidden("Only the creator, the group leader or project editors can delete this blackboard");
        }
        if (b.getId().equals(p.getMainBlackboard().getId())) {
            throw new ApiException(409, "main_blackboard", "The main blackboard cannot be deleted. Make another one main first.");
        }
        Object impact = !dryRun ? null : J.obj("wouldDelete", J.obj("blackboardId", blackboardId, "elements", b.getElements().size(),
                "placementsOnOtherBlackboards", elements.findByLinkedBlackboardId(b.getId()).size()));
        ActivityService.Builder entry = log("blackboard.deleted", p, b);
        TrashItem item = boards.delete(p, b, me);
        entry.data(J.obj("trashId", Ids.enc("trash", item.id))).save();
        return DryRun.finish(dryRun, 204, impact);
    }

    /** Re-creates a deleted board and its elements from the trash. */
    public Blackboard restoreBoard(Project p, TrashItem item) {
        Long originalId = item.originalId;
        Blackboard b = boards.restore(p, item, access.ctx().userId, access.member(p));
        log("blackboard.restored", p, b).data(J.obj("restoredFromId", Ids.enc(Ids.BLACKBOARD, originalId))).save();
        return b;
    }

    @PostMapping({"/projects/{projectId}/blackboard/resize", "/projects/{projectId}/blackboards/{blackboardId}/resize"})
    @RequireScope("blackboard:write")
    public Map<String, Object> resize(@PathVariable String projectId, @PathVariable(required = false) String blackboardId,
                                      @RequestBody(required = false) JsonNode body) {
        Project p = locked(projectId);
        Blackboard b = board(p, blackboardId);
        Patch req = new Patch(body);
        String edge = req.oneOf("edge", "TOP", "BOTTOM", "LEFT", "RIGHT");
        Integer delta = req.integer("delta");
        if (edge == null) throw ApiException.invalid("edge", "required", "is required");
        if (delta == null || delta == 0) throw ApiException.invalid("delta", "required", "must be a non-zero integer");
        int minRow = b.getMinRow(), maxRow = b.getMaxRow(), minCol = b.getMinCol(), maxCol = b.getMaxCol();
        switch (edge) {
            case "TOP" -> minRow -= delta;
            case "BOTTOM" -> maxRow += delta;
            case "LEFT" -> minCol -= delta;
            default -> maxCol += delta;
        }
        if (maxRow < minRow || maxCol < minCol) throw ApiException.invalid("delta", "range", "the board must keep at least one row and column");
        if (maxRow - minRow + 1 > MAX_SPAN || maxCol - minCol + 1 > MAX_SPAN) throw ApiException.invalid("delta", "range", "the board is limited to " + MAX_SPAN + " rows and columns");
        for (BlackboardElement e : b.getElements()) {
            if (e.getRow() == null) continue;
            if (e.getRow() < minRow || e.getRow() + e.getHeight() - 1 > maxRow || e.getCol() < minCol || e.getCol() + e.getWidth() - 1 > maxCol) {
                throw new ApiException(409, "not_empty", "Only empty rows or columns can be removed").with("elementId", Ids.enc(Ids.ELEMENT, e.getId()));
            }
        }
        Map<String, Object> before = views.blackboard(b);
        boards.setBounds(b, minRow, maxRow, minCol, maxCol);
        Diff d = new Diff();
        d.put("bounds", before.get("bounds"), views.blackboard(b).get("bounds"));
        log("blackboard.updated", p, b).changes(d).save();
        return views.blackboard(b);
    }

    @PostMapping({"/projects/{projectId}/blackboard/shrink-to-fit", "/projects/{projectId}/blackboards/{blackboardId}/shrink-to-fit"})
    @RequireScope("blackboard:write")
    public Map<String, Object> shrink(@PathVariable String projectId, @PathVariable(required = false) String blackboardId) {
        Project p = locked(projectId);
        Blackboard b = board(p, blackboardId);
        Map<String, Object> before = views.blackboard(b);
        List<BlackboardElement> placed = b.getElements().stream().filter(e -> e.getRow() != null && e.getCol() != null).toList();
        if (placed.isEmpty()) {
            boards.setBounds(b, 0, DEFAULT_SIZE - 1, 0, DEFAULT_SIZE - 1);
        } else {
            int[] rows = expand(placed.stream().mapToInt(BlackboardElement::getRow).min().getAsInt(),
                    placed.stream().mapToInt(e -> e.getRow() + e.getHeight() - 1).max().getAsInt());
            int[] cols = expand(placed.stream().mapToInt(BlackboardElement::getCol).min().getAsInt(),
                    placed.stream().mapToInt(e -> e.getCol() + e.getWidth() - 1).max().getAsInt());
            boards.setBounds(b, rows[0], rows[1], cols[0], cols[1]);
        }
        Diff d = new Diff();
        d.put("bounds", before.get("bounds"), views.blackboard(b).get("bounds"));
        if (!d.isEmpty()) log("blackboard.updated", p, b).changes(d).save();
        return views.blackboard(b);
    }

    /** Same padding rule as the web app: at least DEFAULT_SIZE cells, centred on the content. */
    private static int[] expand(int min, int max) {
        int size = max - min + 1;
        if (size >= DEFAULT_SIZE) return new int[]{min, max};
        int deficit = DEFAULT_SIZE - size;
        return new int[]{min - deficit / 2, max + (deficit - deficit / 2)};
    }

    // ---------- elements ----------

    @GetMapping({"/projects/{projectId}/blackboard/elements", "/projects/{projectId}/blackboards/{blackboardId}/elements"})
    @RequireScope("blackboard:read")
    public Map<String, Object> list(@PathVariable String projectId, @PathVariable(required = false) String blackboardId, HttpServletRequest req) {
        Blackboard b = board(access.project(projectId, "PROJECT_VIEW"), blackboardId);
        ListQuery q = ListQuery.of(req);
        Boolean staged = q.bool("staged");
        String type = q.param("attachmentType");
        List<BlackboardElement> list = b.getElements().stream()
                .filter(e -> staged == null || staged == (e.getRow() == null))
                .filter(e -> type == null || e.getAttachmentType() != null && e.getAttachmentType().name().equalsIgnoreCase(type))
                .sorted(Comparator.comparing(BlackboardElement::getId)).toList();
        Map<String, Comparator<BlackboardElement>> sorts = Map.of("createdAt", Comparator.comparing(BlackboardElement::getCreatedAt));
        return q.page(list, sorts, views::element);
    }

    @GetMapping("/projects/{projectId}/blackboard/elements/{elementId}")
    @RequireScope("blackboard:read")
    public Map<String, Object> getElement(@PathVariable String projectId, @PathVariable String elementId) {
        return views.element(element(access.project(projectId, "PROJECT_VIEW"), elementId));
    }

    private static AttachmentType attachmentType(Patch b) {
        String raw = b.str("attachmentType");
        if (raw == null) raw = b.str("type");
        if (raw == null) return AttachmentType.NONE;
        String v = raw.toUpperCase();
        if (v.equals("TEXT")) v = "NONE";
        if (v.equals("REFERENCE")) {
            Patch r = b.obj("reference");
            String target = r == null || r.str("type") == null ? "TASK" : r.str("type").toUpperCase();
            v = target + "_REFERENCE";
        }
        try {
            AttachmentType t = AttachmentType.valueOf(v);
            if (t == AttachmentType.OTHER_A || t == AttachmentType.OTHER_B) throw new IllegalArgumentException();
            return t;
        } catch (IllegalArgumentException ex) {
            throw ApiException.invalid("attachmentType", "enum", "must be NONE (text), IMAGE, PDF, LINK, TASK_REFERENCE, EVENT_REFERENCE or BLACKBOARD_REFERENCE");
        }
    }

    private static int span(Patch b, String f, int def) {
        Integer v = b.integer(f);
        int out = v == null ? def : v;
        if (out < 1 || out > 50) throw ApiException.invalid(f, "range", "must be between 1 and 50");
        return out;
    }

    private void place(Blackboard b, BlackboardElement self, int row, int col, int width, int height) {
        if (row < b.getMinRow() || col < b.getMinCol() || row + height - 1 > b.getMaxRow() || col + width - 1 > b.getMaxCol()) {
            throw new ApiException(409, "out_of_bounds", "The element does not fit inside the board; resize the board first")
                    .with("bounds", views.blackboard(b).get("bounds"));
        }
        for (BlackboardElement o : b.getElements()) {
            if (o.getRow() == null || o.getCol() == null || o == self || self.getId() != null && self.getId().equals(o.getId())) continue;
            boolean overlap = row < o.getRow() + o.getHeight() && o.getRow() < row + height && col < o.getCol() + o.getWidth() && o.getCol() < col + width;
            if (overlap) throw new ApiException(409, "overlap", "The element would overlap another element").with("elementId", Ids.enc(Ids.ELEMENT, o.getId()));
        }
    }

    private StoredFile file(Project p, Patch b, String mimePrefix) {
        Long id = b.id("fileId", Ids.FILE);
        if (id == null) return null;
        StoredFile f = files.findById(id).filter(x -> p.getId().equals(x.projectId) || x.projectId == null && access.ctx().userId.equals(x.ownerUserId))
                .orElseThrow(() -> ApiException.invalid("fileId", "not_found", "file not found"));
        if (!f.mimeType.startsWith(mimePrefix)) throw ApiException.invalid("fileId", "type", "must be a " + mimePrefix + " file");
        return f;
    }

    private static String referenceId(Patch b) {
        Patch r = b.obj("reference");
        if (r == null) throw ApiException.invalid("reference", "required", "is required for reference elements");
        return r.requireStr("id");
    }

    /** The board an element on {@code on} should show. Cycles through other boards are fine. */
    private Blackboard linkedBoard(Project p, Blackboard on, Patch b) {
        Long id = Ids.tryDec(Ids.BLACKBOARD, referenceId(b));
        Blackboard target = id == null ? null : boards.find(p, id).orElse(null);
        if (target == null) throw ApiException.invalid("reference.id", "not_found", "must be a blackboard in this project");
        if (target.getId().equals(on.getId())) throw ApiException.invalid("reference.id", "self_reference", "a blackboard cannot be placed on itself");
        return target;
    }

    private String reference(Project p, Patch b, AttachmentType type) {
        String id = referenceId(b);
        if (type == AttachmentType.TASK_REFERENCE) {
            Long tid = Ids.tryDec(Ids.TASK, id);
            if (tid == null || p.getTasks().stream().noneMatch(t -> t.getId().equals(tid))) throw ApiException.invalid("reference.id", "not_found", "must be a task in this project");
            return Views.REF_PREFIX + "TASK:" + tid;
        }
        Long eid = Ids.tryDec(Ids.EVENT, id);
        if (eid == null || p.getEvents().stream().noneMatch(e -> e.getId().equals(eid))) throw ApiException.invalid("reference.id", "not_found", "must be an event in this project");
        return Views.REF_PREFIX + "EVENT:" + eid;
    }

    private static String url(String raw) {
        try {
            return LinkPreviewService.parseWebUrl(raw).toString();
        } catch (RuntimeException ex) {
            throw ApiException.invalid("url", "format", "must be a public http(s) URL");
        }
    }

    @PostMapping({"/projects/{projectId}/blackboard/elements", "/projects/{projectId}/blackboards/{blackboardId}/elements"})
    @RequireScope("blackboard:write")
    public ResponseEntity<Object> create(@PathVariable String projectId, @PathVariable(required = false) String blackboardId,
                                         @RequestBody(required = false) JsonNode body) {
        Project p = locked(projectId);
        Blackboard b = board(p, blackboardId);
        Patch req = new Patch(body);
        AttachmentType type = attachmentType(req);
        BlackboardElement el = new BlackboardElement();
        el.setBlackboard(b);
        el.setCreator(access.member(p));
        el.setAttachmentType(type);
        el.setType(type == AttachmentType.IMAGE ? (req.str("text") != null ? ElementType.BOTH : ElementType.IMAGE) : ElementType.TEXT);
        el.setWidth(span(req, "width", 1));
        el.setHeight(span(req, "height", 1));
        String text = req.str("text", 10000);
        el.setTextContent(text);
        StoredFile f = null;
        switch (type) {
            case NONE -> { if (text == null || text.isBlank()) throw ApiException.invalid("text", "required", "a text element needs text"); }
            case LINK -> el.setLinkUrl(url(req.requireStr("url")));
            case IMAGE -> { f = file(p, req, "image/"); if (f == null && req.str("url") == null) throw ApiException.invalid("fileId", "required", "pass fileId (or url) for an image"); }
            case PDF -> { f = file(p, req, "application/pdf"); if (f == null) throw ApiException.invalid("fileId", "required", "pass the fileId of an uploaded PDF"); }
            case TASK_REFERENCE, EVENT_REFERENCE -> el.setLinkUrl(reference(p, req, type));
            case BLACKBOARD_REFERENCE -> el.setLinkedBlackboard(linkedBoard(p, b, req));
            default -> { }
        }
        Integer row = req.integer("row"), col = req.integer("col");
        if ((row == null) != (col == null)) throw ApiException.invalid("row", "pair", "pass both row and col, or neither to stage the element");
        if (row != null) {
            place(b, el, row, col, el.getWidth(), el.getHeight());
            el.setRow(row);
            el.setCol(col);
        } else {
            boards.toShelf(el);
        }
        elements.save(el);
        b.getElements().add(el);
        if (type == AttachmentType.IMAGE) {
            if (f != null) el.setImageUrl(images.store(new BytesMultipartFile(fileStore.read(f), f.name, f.mimeType), el.getId()));
            else el.setImageUrl(url(req.str("url")));
        }
        if (type == AttachmentType.PDF) {
            PdfStorageService.StoredPdf stored = pdfs.store(new BytesMultipartFile(fileStore.read(f), f.name, f.mimeType), el.getId());
            el.setPdfUrl(stored.pdfUrl());
            el.setPdfThumbnailUrl(stored.thumbnailUrl());
            el.setPdfFileName(stored.originalFileName());
        }
        elements.flush();
        live.elementSaved(el);
        log("element.created", p, el).save();
        return ResponseEntity.status(201).body(views.element(el));
    }

    @PatchMapping("/projects/{projectId}/blackboard/elements/{elementId}")
    @RequireScope("blackboard:write")
    public Map<String, Object> update(@PathVariable String projectId, @PathVariable String elementId,
                                      @RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        Project p = locked(projectId);
        BlackboardElement el = element(p, elementId);
        Concurrency.check(req, el.getVersion() == null ? 0 : el.getVersion(), () -> views.element(el));
        Patch b = new Patch(body);
        Diff d = new Diff();
        if (b.has("text")) {
            String v = b.str("text", 10000);
            if (el.getAttachmentType() == AttachmentType.NONE && (v == null || v.isBlank())) throw ApiException.invalid("text", "required", "a text element needs text");
            d.put("text", el.getTextContent(), v);
            el.setTextContent(v);
        }
        if (b.has("url")) {
            if (el.getAttachmentType() == AttachmentType.LINK) {
                String v = url(b.requireStr("url"));
                d.put("url", el.getLinkUrl(), v);
                el.setLinkUrl(v);
            } else if (el.getAttachmentType() == AttachmentType.IMAGE) {
                String v = url(b.requireStr("url"));
                d.put("imageUrl", el.getImageUrl(), v);
                el.setImageUrl(v);
            } else throw ApiException.invalid("url", "not_applicable", "only link and image elements have a url");
        }
        if (b.has("fileId")) {
            if (el.getAttachmentType() == AttachmentType.IMAGE) {
                StoredFile f = file(p, b, "image/");
                el.setImageUrl(images.store(new BytesMultipartFile(fileStore.read(f), f.name, f.mimeType), el.getId()));
                d.put("fileId", null, Ids.enc(Ids.FILE, f.id));
            } else if (el.getAttachmentType() == AttachmentType.PDF) {
                StoredFile f = file(p, b, "application/pdf");
                PdfStorageService.StoredPdf stored = pdfs.store(new BytesMultipartFile(fileStore.read(f), f.name, f.mimeType), el.getId());
                el.setPdfUrl(stored.pdfUrl());
                el.setPdfThumbnailUrl(stored.thumbnailUrl());
                el.setPdfFileName(stored.originalFileName());
                d.put("fileId", null, Ids.enc(Ids.FILE, f.id));
            } else throw ApiException.invalid("fileId", "not_applicable", "only image and PDF elements have a file");
        }
        if (b.has("reference")) {
            Object before = views.element(el).get("reference");
            switch (el.getAttachmentType() == null ? AttachmentType.NONE : el.getAttachmentType()) {
                case TASK_REFERENCE, EVENT_REFERENCE -> el.setLinkUrl(reference(p, b, el.getAttachmentType()));
                case BLACKBOARD_REFERENCE -> el.setLinkedBlackboard(linkedBoard(p, el.getBlackboard(), b));
                default -> throw ApiException.invalid("reference", "not_applicable", "only reference elements have a reference");
            }
            d.put("reference", before, views.element(el).get("reference"));
        }
        if (b.has("row") || b.has("col") || b.has("width") || b.has("height")) {
            int width = b.has("width") ? span(b, "width", el.getWidth()) : el.getWidth();
            int height = b.has("height") ? span(b, "height", el.getHeight()) : el.getHeight();
            Integer row = b.has("row") ? b.integer("row") : el.getRow();
            Integer col = b.has("col") ? b.integer("col") : el.getCol();
            if ((row == null) != (col == null)) throw ApiException.invalid("row", "pair", "pass both row and col, or use unstage");
            if (row != null) place(el.getBlackboard(), el, row, col, width, height);
            d.put("geometry", J.obj("row", el.getRow(), "col", el.getCol(), "width", el.getWidth(), "height", el.getHeight()),
                    J.obj("row", row, "col", col, "width", width, "height", height));
            if (row == null && el.getRow() != null) boards.toShelf(el);
            el.setRow(row);
            el.setCol(col);
            el.setWidth(width);
            el.setHeight(height);
        }
        elements.saveAndFlush(el);
        live.elementSaved(el);
        if (!d.isEmpty()) log("element.updated", p, el).changes(d).save();
        return views.element(el);
    }

    @PostMapping("/projects/{projectId}/blackboard/elements/{elementId}/unstage")
    @RequireScope("blackboard:write")
    public Map<String, Object> unstage(@PathVariable String projectId, @PathVariable String elementId) {
        Project p = locked(projectId);
        BlackboardElement el = element(p, elementId);
        if (el.getRow() != null) {
            Diff d = new Diff();
            d.put("geometry", J.obj("row", el.getRow(), "col", el.getCol()), J.obj("row", null, "col", null));
            boards.toShelf(el);
            elements.saveAndFlush(el);
            live.elementSaved(el);
            log("element.updated", p, el).changes(d).save();
        }
        return views.element(el);
    }

    @DeleteMapping("/projects/{projectId}/blackboard/elements/{elementId}")
    @RequireScope("blackboard:write")
    public ResponseEntity<Void> delete(@PathVariable String projectId, @PathVariable String elementId) {
        Project p = locked(projectId);
        BlackboardElement el = element(p, elementId);
        boolean creator = el.getCreator() != null && el.getCreator().getUser().getId().equals(access.ctx().userId);
        if (!creator && !p.getWorkGroup().isLeader(access.ctx().userId) && !access.has(p, "PROJECT_EDIT")) {
            throw ApiException.forbidden("Only the creator, the group leader or project editors can delete this element");
        }
        Map<String, Object> snap = boards.snapshot(el);
        TrashItem item = boards.trash(p, "ELEMENT", el.getId(), Objects.toString(snap.get("text"), "element"), snap, access.ctx().userId);
        log("element.deleted", p, el).data(J.obj("trashId", Ids.enc("trash", item.id))).save();
        el.getBlackboard().getElements().remove(el);
        elements.delete(el);
        elements.flush();
        live.elementDeleted(p, el.getBlackboard().getId(), el.getId());
        return ResponseEntity.noContent().build();
    }

    /**
     * Re-creates a deleted element from its trash snapshot, on its old board (the main one if
     * that is gone), and in the shelf if its old cells are taken.
     */
    @SuppressWarnings("unchecked")
    public BlackboardElement restore(Project p, TrashItem item) {
        boards.lock(p);
        Map<String, Object> s = (Map<String, Object>) views.readJson(item.snapshot);
        Long oldBoard = Ids.tryDec(Ids.BLACKBOARD, (String) s.get("blackboardId"));
        Blackboard b = (oldBoard == null ? Optional.<Blackboard>empty() : boards.find(p, oldBoard)).orElseGet(() -> boards.main(p));
        BlackboardElement el = boards.fromSnapshot(p, b, s, access.member(p));
        if (s.get("row") instanceof Number r && s.get("col") instanceof Number c) {
            try {
                place(b, el, r.intValue(), c.intValue(), el.getWidth(), el.getHeight());
                el.setRow(r.intValue());
                el.setCol(c.intValue());
            } catch (ApiException taken) {
                // left in the tray
            }
        }
        if (el.getRow() == null) boards.toShelf(el);
        elements.save(el);
        b.getElements().add(el);
        trash.delete(item);
        elements.flush();
        live.elementSaved(el);
        log("element.restored", p, el).data(J.obj("restoredFromId", Ids.enc(Ids.ELEMENT, item.originalId))).save();
        return el;
    }

    // ---------- link previews ----------

    @GetMapping("/link-preview")
    @RequireScope("blackboard:read")
    public Map<String, Object> linkPreview(@RequestParam String url) {
        String safe = url(url);
        LinkPreviewDto d = previews.fetchPreview(safe);
        return J.obj("url", d.url(), "title", d.title(), "description", d.description(), "imageUrl", d.imageUrl(), "siteName", d.siteName());
    }
}
