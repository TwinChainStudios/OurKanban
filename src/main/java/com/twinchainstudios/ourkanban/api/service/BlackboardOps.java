package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiException;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.J;
import com.twinchainstudios.ourkanban.api.model.TrashItem;
import com.twinchainstudios.ourkanban.api.repo.TrashRepo;
import com.twinchainstudios.ourkanban.exception.ConflictException;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.BlackboardElementRepository;
import com.twinchainstudios.ourkanban.repository.domain.BlackboardRepository;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;

/**
 * The boards of a project: which one is main, creating, renaming, deleting and restoring
 * them. Shared by the web app's endpoints and the public API, so both follow the same rules
 * and push the same live updates.
 *
 * Boards form a graph, not a tree: an element can show any other board, including one that
 * (indirectly) contains it. Nothing here or in the JSON views follows those references.
 */
@Service
public class BlackboardOps {

    public static final int MAX_BOARDS = 100;
    static final Duration TRASH_RETENTION = Duration.ofDays(30);

    private final BlackboardRepository boards;
    private final BlackboardElementRepository elements;
    private final TrashRepo trash;
    private final Views views;
    private final LiveSync live;

    public BlackboardOps(BlackboardRepository boards, BlackboardElementRepository elements, TrashRepo trash,
                         Views views, LiveSync live) {
        this.boards = boards;
        this.elements = elements;
        this.trash = trash;
        this.views = views;
        this.live = live;
    }

    /** Call before reading the boards or elements a write depends on. */
    public void lock(Project p) {
        boards.lockProject(p.getId());
    }

    /** The project's main board, created on first use. */
    public Blackboard main(Project p) {
        if (p.getBlackboards().isEmpty()) {
            lock(p);
            // Someone else may have created it while we waited for the lock.
            p.getBlackboards().addAll(boards.findByProjectIdOrderById(p.getId()));
            if (p.getBlackboards().isEmpty()) {
                Blackboard b = new Blackboard();
                b.setMain(true);
                add(p, b);
            }
        }
        return p.getMainBlackboard();
    }

    public Optional<Blackboard> find(Project p, Long boardId) {
        return boards.findByIdAndProjectId(boardId, p.getId());
    }

    private void add(Project p, Blackboard b) {
        b.setProject(p);
        b.setListPosition(p.getBlackboards().stream().mapToInt(Blackboard::getListPosition).max().orElse(-1) + 1);
        boards.save(b);
        p.getBlackboards().add(b);
    }

    public Blackboard create(Project p, String name, Long userId) {
        lock(p);
        main(p);
        if (p.getBlackboards().size() >= MAX_BOARDS) {
            throw new ConflictException("A project can have at most " + MAX_BOARDS + " blackboards");
        }
        Blackboard b = new Blackboard();
        b.setName(name == null || name.isBlank() ? freeName(p) : name.trim());
        b.setCreatedByUserId(userId);
        add(p, b);
        live.boardsChanged(p);
        return b;
    }

    private static String freeName(Project p) {
        Set<String> used = new HashSet<>();
        for (Blackboard b : p.getBlackboards()) used.add(b.getName().toLowerCase());
        int n = p.getBlackboards().size() + 1;
        while (used.contains((Blackboard.DEFAULT_NAME + " " + n).toLowerCase())) n++;
        return Blackboard.DEFAULT_NAME + " " + n;
    }

    public void rename(Blackboard b, String name) {
        b.setName(name.trim());
        changed(b);
    }

    /**
     * Puts the project's boards in the given order. Boards it does not name (someone may have
     * just added one) keep their order after the rest, and unknown ids are ignored.
     */
    public void reorder(Project p, List<Long> ids) {
        List<Blackboard> sorted = inOrder(p.getBlackboards(), Blackboard::getId, ids);
        for (int i = 0; i < sorted.size(); i++) sorted.get(i).setListPosition(i);
        p.getBlackboards().sort(Comparator.comparing(Blackboard::getListPosition));
        boards.flush();
        live.boardsChanged(p);
    }

    /** Elements in the shelf of a board, in order. */
    public static List<BlackboardElement> shelf(Blackboard b) {
        return b.getElements().stream().filter(e -> e.getRow() == null || e.getCol() == null)
                .sorted(Comparator.comparing(BlackboardElement::getShelfPosition)
                        .thenComparing(BlackboardElement::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /** Takes an element off the grid, or adds a new one, at the end of its board's shelf. */
    public void toShelf(BlackboardElement el) {
        el.setShelfPosition(shelf(el.getBlackboard()).stream().filter(e -> e != el)
                .mapToInt(BlackboardElement::getShelfPosition).max().orElse(-1) + 1);
        el.setRow(null);
        el.setCol(null);
    }

    /** Same rules as {@link #reorder} for the elements in a board's shelf. */
    public void reorderShelf(Blackboard b, List<Long> ids) {
        List<BlackboardElement> sorted = inOrder(shelf(b), BlackboardElement::getId, ids);
        List<BlackboardElement> moved = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            if (sorted.get(i).getShelfPosition() == i) continue;
            sorted.get(i).setShelfPosition(i);
            moved.add(sorted.get(i));
        }
        elements.flush();
        moved.forEach(live::elementSaved);
    }

    private static <T> List<T> inOrder(List<T> items, Function<T, Long> id, List<Long> ids) {
        Map<Long, Integer> place = new HashMap<>();
        for (Long i : ids) place.putIfAbsent(i, place.size());
        // The sort is stable, so items that are not named stay in their current order.
        return items.stream().sorted(Comparator.comparing(t -> place.getOrDefault(id.apply(t), Integer.MAX_VALUE))).toList();
    }

    public void makeMain(Project p, Blackboard target) {
        for (Blackboard b : p.getBlackboards()) {
            boolean main = b.getId().equals(target.getId());
            if (b.isMain() == main) continue;
            b.setMain(main);
            b.bumpRevision();
        }
        boards.flush();
        live.boardsChanged(p);
    }

    public void setBounds(Blackboard b, int minRow, int maxRow, int minCol, int maxCol) {
        b.setMinRow(minRow);
        b.setMaxRow(maxRow);
        b.setMinCol(minCol);
        b.setMaxCol(maxCol);
        changed(b);
    }

    private void changed(Blackboard b) {
        b.bumpRevision();
        boards.flush();
        live.boardsChanged(b.getProject());
    }

    /**
     * Moves a board and its elements to the trash, and removes the elements on other boards
     * that showed it. The main board cannot be deleted, so a project always keeps one.
     */
    public TrashItem delete(Project p, Blackboard b, Long userId) {
        if (b.getId().equals(p.getMainBlackboard().getId())) {
            throw new ConflictException("The main blackboard cannot be deleted. Make another one main first.");
        }
        Map<String, Object> snapshot = J.obj(
                "name", b.getName(),
                "createdByUserId", b.getCreatedByUserId(),
                "bounds", views.blackboard(b).get("bounds"),
                "elements", b.getElements().stream().map(this::snapshot).toList());
        TrashItem item = trash(p, "BLACKBOARD", b.getId(), b.getName(), snapshot, userId);

        for (BlackboardElement shown : elements.findByLinkedBlackboardId(b.getId())) {
            Blackboard on = shown.getBlackboard();
            if (on.getId().equals(b.getId())) continue; // goes with the board
            on.getElements().remove(shown); // orphanRemoval deletes it
            live.elementDeleted(p, on.getId(), shown.getId());
        }
        elements.flush();
        p.getBlackboards().remove(b);
        boards.delete(b);
        boards.flush();
        live.boardsChanged(p);
        return item;
    }

    public TrashItem trash(Project p, String type, Long originalId, String label, Map<String, Object> snapshot, Long userId) {
        TrashItem item = new TrashItem();
        item.projectId = p.getId();
        item.type = type;
        item.originalId = originalId;
        item.label = label != null && label.length() > 200 ? label.substring(0, 200) : label;
        item.snapshot = views.writeJson(snapshot);
        item.deletedByUserId = userId;
        item.expiresAt = Instant.now().plus(TRASH_RETENTION);
        return trash.save(item);
    }

    // ---------- element snapshots ----------

    /** Everything needed to recreate an element. A nested board is kept as an id only. */
    public Map<String, Object> snapshot(BlackboardElement el) {
        Map<String, Object> snap = views.element(el);
        snap.put("rawLinkUrl", el.getLinkUrl());
        snap.put("pdfFileName", el.getPdfFileName());
        snap.put("pdfThumbnailUrl", el.getPdfThumbnailUrl());
        snap.put("pdfUrl", el.getPdfUrl());
        return snap;
    }

    /** Recreates an element on a board, in the shelf. The caller places it. */
    public BlackboardElement fromSnapshot(Project p, Blackboard b, Map<String, Object> s, ProjectMember fallbackCreator) {
        BlackboardElement el = new BlackboardElement();
        el.setAttachmentType(AttachmentType.valueOf(String.valueOf(s.getOrDefault("attachmentType", "NONE"))));
        if (el.getAttachmentType() == AttachmentType.BLACKBOARD_REFERENCE) {
            Object target = s.get("reference") instanceof Map<?, ?> r ? r.get("id") : null;
            Long targetId = Ids.tryDec(Ids.BLACKBOARD, target == null ? null : target.toString());
            el.setLinkedBlackboard(targetId == null ? null : find(p, targetId).orElse(null));
            if (el.getLinkedBlackboard() == null) throw ApiException.conflict("The blackboard this element showed no longer exists");
        }
        Long creatorId = Ids.tryDec(Ids.MEMBER, (String) s.get("creatorId"));
        el.setCreator(p.getMembers().stream().filter(m -> m.getId().equals(creatorId)).findFirst().orElse(fallbackCreator));
        el.setBlackboard(b);
        el.setType(el.getAttachmentType() == AttachmentType.IMAGE ? ElementType.IMAGE : ElementType.TEXT);
        el.setWidth(((Number) s.getOrDefault("width", 1)).intValue());
        el.setHeight(((Number) s.getOrDefault("height", 1)).intValue());
        el.setShelfPosition(s.get("shelfPosition") instanceof Number n ? n.intValue() : 0);
        el.setTextContent((String) s.get("text"));
        el.setImageUrl((String) s.get("imageUrl"));
        el.setPdfUrl((String) s.get("pdfUrl"));
        el.setPdfThumbnailUrl((String) s.get("pdfThumbnailUrl"));
        el.setPdfFileName((String) s.get("pdfFileName"));
        el.setLinkUrl((String) s.get("rawLinkUrl"));
        return el;
    }

    /** Brings back a deleted board with its elements. Elements showing boards that are gone are left out. */
    @SuppressWarnings("unchecked")
    public Blackboard restore(Project p, TrashItem item, Long userId, ProjectMember fallbackCreator) {
        lock(p);
        Map<String, Object> s = (Map<String, Object>) views.readJson(item.snapshot);
        Blackboard b = create(p, (String) s.get("name"), s.get("createdByUserId") instanceof Number n ? n.longValue() : userId);
        Map<String, Object> bounds = (Map<String, Object>) s.get("bounds");
        applyBounds(b, bounds);
        for (Map<String, Object> snap : (List<Map<String, Object>>) s.get("elements")) {
            BlackboardElement el;
            try {
                el = fromSnapshot(p, b, snap, fallbackCreator);
            } catch (ApiException targetGone) {
                continue;
            }
            el.setRow(snap.get("row") instanceof Number n ? n.intValue() : null);
            el.setCol(snap.get("col") instanceof Number n ? n.intValue() : null);
            elements.save(el);
            b.getElements().add(el);
        }
        elements.flush();
        trash.delete(item);
        live.boardsChanged(p);
        b.getElements().forEach(live::elementSaved);
        return b;
    }

    static void applyBounds(Blackboard b, Map<String, Object> bounds) {
        if (bounds == null) return;
        b.setMinRow(((Number) bounds.get("minRow")).intValue());
        b.setMaxRow(((Number) bounds.get("maxRow")).intValue());
        b.setMinCol(((Number) bounds.get("minCol")).intValue());
        b.setMaxCol(((Number) bounds.get("maxCol")).intValue());
    }
}
