package com.twinchainstudios.ourkanban.service.domain;

import com.twinchainstudios.ourkanban.api.service.BlackboardOps;
import com.twinchainstudios.ourkanban.api.service.LiveSync;
import com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard.*;
import com.twinchainstudios.ourkanban.exception.ConflictException;
import com.twinchainstudios.ourkanban.exception.ForbiddenOperationException;
import com.twinchainstudios.ourkanban.exception.NotFoundException;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.BlackboardElementRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Blackboard actions of the web app. A null boardId means the project's main board. Every
 * change is pushed to everyone who has the project open (see LiveSync).
 *
 * Writes take the project's blackboard lock first and run at READ_COMMITTED, so after waiting
 * for a teammate's change they see it instead of an older snapshot.
 */
@Service
public class BlackboardService {

    private final BlackboardElementRepository elementRepository;
    private final BlackboardImageStorageService imageStorageService;
    private final PdfStorageService pdfStorageService;
    private final LinkPreviewService linkPreviewService;
    private final ProjectService projectService;
    private final BlackboardOps boards;
    private final LiveSync live;
    private final EntityManager em;

    public BlackboardService(
            BlackboardElementRepository elementRepository,
            BlackboardImageStorageService imageStorageService,
            PdfStorageService pdfStorageService,
            LinkPreviewService linkPreviewService,
            ProjectService projectService,
            BlackboardOps boards,
            LiveSync live,
            EntityManager em) {
        this.elementRepository = elementRepository;
        this.imageStorageService = imageStorageService;
        this.pdfStorageService = pdfStorageService;
        this.linkPreviewService = linkPreviewService;
        this.projectService = projectService;
        this.boards = boards;
        this.live = live;
        this.em = em;
    }

    // --- boards ---

    /** Every board with its miniature. Two queries, however many boards there are. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<BlackboardSummaryDto> listBoards(Long projectId, String username) {
        Project project = projectService.getProjectAndVerifyMembership(projectId, username);
        boards.main(project);
        Map<Long, List<BlackboardPreviewElementDto>> previews = elementRepository.findPreviews(projectId).stream()
                .collect(Collectors.groupingBy(BlackboardPreviewElementDto::blackboardId));
        return project.getBlackboards().stream()
                .map(b -> new BlackboardSummaryDto(BlackboardInfoDto.from(b), previews.getOrDefault(b.getId(), List.of())))
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardDto getBoard(Long projectId, Long boardId, String username) {
        Project project = projectService.getProjectAndVerifyMembership(projectId, username);
        return BlackboardDto.from(board(project, boardId));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardInfoDto createBoard(Long projectId, String username, BlackboardNameRequest request) {
        Project project = locked(projectId, username);
        ProjectMember member = resolveMember(project, username);
        return BlackboardInfoDto.from(boards.create(project, request.name(), member.accountId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardInfoDto renameBoard(Long projectId, Long boardId, String username, BlackboardNameRequest request) {
        if (request.name() == null || request.name().isBlank()) {
            throw new ConflictException("A blackboard needs a name");
        }
        Blackboard board = board(locked(projectId, username), boardId);
        boards.rename(board, request.name());
        return BlackboardInfoDto.from(board);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardInfoDto makeMainBoard(Long projectId, Long boardId, String username) {
        Project project = locked(projectId, username);
        Blackboard board = board(project, boardId);
        boards.makeMain(project, board);
        return BlackboardInfoDto.from(board);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteBoard(Long projectId, Long boardId, String username) {
        Project project = locked(projectId, username);
        Blackboard board = board(project, boardId);
        Long userId = resolveMember(project, username).accountId();
        if (!userId.equals(board.getCreatedByUserId()) && !project.getWorkGroup().isLeader(userId)) {
            throw new ForbiddenOperationException("Only the creator or the group leader can delete this blackboard");
        }
        boards.delete(project, board, userId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reorderBoards(Long projectId, String username, List<Long> ids) {
        boards.reorder(locked(projectId, username), ids);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reorderShelf(Long projectId, Long boardId, String username, List<Long> ids) {
        boards.reorderShelf(board(locked(projectId, username), boardId), ids);
    }

    // --- elements ---

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardElementDto addElement(Long projectId, Long boardId, String username, CreateElementRequest request) {
        Project project = locked(projectId, username);
        Blackboard board = board(project, boardId);
        ProjectMember member = resolveMember(project, username);
        if (request.attachmentType() == AttachmentType.LINK
                && (request.linkUrl() == null || request.linkUrl().isBlank())) {
            throw new ConflictException("A link element needs a URL");
        }
        if (request.attachmentType() == AttachmentType.NONE
                && (request.textContent() == null || request.textContent().isBlank())) {
            throw new ConflictException("Add some text, or choose an image, PDF, or link");
        }
        BlackboardElement element = new BlackboardElement();
        element.setBlackboard(board);
        element.setCreator(member);
        element.setAttachmentType(request.attachmentType());
        element.setWidth(request.width());
        element.setHeight(request.height());
        element.setTextContent(request.textContent());
        if (request.attachmentType() == AttachmentType.LINK) {
            element.setLinkUrl(LinkPreviewService.parseWebUrl(request.linkUrl()).toString());
        }
        if (request.attachmentType() == AttachmentType.BLACKBOARD_REFERENCE) {
            if (request.linkedBlackboardId() == null) {
                throw new ConflictException("Choose the blackboard to show");
            }
            if (request.linkedBlackboardId().equals(board.getId())) {
                throw new ConflictException("A blackboard cannot be placed on itself");
            }
            element.setLinkedBlackboard(board(project, request.linkedBlackboardId()));
        }

        if (request.row() != null && request.col() != null) {
            validatePlacement(board, request.row(), request.col(), request.width(), request.height(), null);
            element.setRow(request.row());
            element.setCol(request.col());
        }
        else {
            boards.toShelf(element);
        }

        element = elementRepository.save(element);
        board.getElements().add(element);
        return saved(element);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardElementDto updateGeometry(
            Long projectId, Long elementId, String username, UpdateGeometryRequest request) {
        BlackboardElement element = getElementOrThrow(locked(projectId, username), elementId);

        validatePlacement(
                element.getBlackboard(), request.row(), request.col(), request.width(), request.height(), elementId);

        element.setRow(request.row());
        element.setCol(request.col());
        element.setWidth(request.width());
        element.setHeight(request.height());

        return saved(element);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardElementDto unstageElement(Long projectId, Long elementId, String username) {
        BlackboardElement element = getElementOrThrow(locked(projectId, username), elementId);

        if (element.getRow() != null) boards.toShelf(element);

        return saved(element);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardElementDto updateContent(
            Long projectId, Long elementId, String username, UpdateContentRequest request) {
        BlackboardElement element = getElementOrThrow(locked(projectId, username), elementId);

        element.setTextContent(request.textContent());
        return saved(element);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardElementDto updateImage(
            Long projectId, Long elementId, String username, MultipartFile file) {
        Project project = projectService.getProjectAndVerifyMembership(projectId, username);
        BlackboardElement element = getElementOrThrow(project, elementId);

        String url = imageStorageService.store(file, elementId);
        lockAndReload(project, element);
        element.setImageUrl(url);

        return saved(element);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardElementDto uploadPdf(Long projectId, Long elementId, String username, MultipartFile file) {
        Project project = projectService.getProjectAndVerifyMembership(projectId, username);
        BlackboardElement element = getElementOrThrow(project, elementId);

        if (element.getAttachmentType() != AttachmentType.PDF) {
            throw new ConflictException("This element isn't a PDF element");
        }

        PdfStorageService.StoredPdf stored = pdfStorageService.store(file, elementId);
        lockAndReload(project, element);
        element.setPdfUrl(stored.pdfUrl());
        element.setPdfThumbnailUrl(stored.thumbnailUrl());
        element.setPdfFileName(stored.originalFileName());

        return saved(element);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardElementDto updateLink(Long projectId, Long elementId, String username, UpdateLinkRequest request) {
        BlackboardElement element = getElementOrThrow(locked(projectId, username), elementId);

        if (element.getAttachmentType() != AttachmentType.LINK) {
            throw new ConflictException("This element isn't a link element");
        }

        element.setLinkUrl(LinkPreviewService.parseWebUrl(request.linkUrl()).toString());
        return saved(element);
    }

    @Transactional(readOnly = true)
    public LinkPreviewDto getLinkPreview(Long projectId, String username, String url) {
        projectService.getProjectAndVerifyMembership(projectId, username);
        return linkPreviewService.fetchPreview(url);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteElement(Long projectId, Long elementId, String username) {
        Project project = locked(projectId, username);
        BlackboardElement element = getElementOrThrow(project, elementId);

        if (!canDelete(project, element, username)) {
            throw new ForbiddenOperationException("Only the creator or the group leader can delete this element");
        }

        if (element.getImageUrl() != null) {
            imageStorageService.delete(elementId);
        }
        if (element.getPdfUrl() != null) {
            pdfStorageService.delete(elementId);
        }
        Blackboard board = element.getBlackboard();
        board.getElements().remove(element);
        elementRepository.delete(element);
        elementRepository.flush();
        live.elementDeleted(project, board.getId(), elementId);
    }

    // --- grid size ---

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardDto addRow(Long projectId, Long boardId, String username, GridEdge edge) {
        Blackboard board = board(locked(projectId, username), boardId);
        if (edge != GridEdge.TOP && edge != GridEdge.BOTTOM) {
            throw new ConflictException("Rows can only be added to the TOP or BOTTOM edge");
        }
        boards.setBounds(board,
                board.getMinRow() - (edge == GridEdge.TOP ? 1 : 0), board.getMaxRow() + (edge == GridEdge.BOTTOM ? 1 : 0),
                board.getMinCol(), board.getMaxCol());
        return BlackboardDto.from(board);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardDto addColumn(Long projectId, Long boardId, String username, GridEdge edge) {
        Blackboard board = board(locked(projectId, username), boardId);
        if (edge != GridEdge.LEFT && edge != GridEdge.RIGHT) {
            throw new ConflictException("Columns can only be added to the LEFT or RIGHT edge");
        }
        boards.setBounds(board, board.getMinRow(), board.getMaxRow(),
                board.getMinCol() - (edge == GridEdge.LEFT ? 1 : 0), board.getMaxCol() + (edge == GridEdge.RIGHT ? 1 : 0));
        return BlackboardDto.from(board);
    }

    private static final int DEFAULT_SIZE = 6;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlackboardDto shrinkToFit(Long projectId, Long boardId, String username) {
        Blackboard board = board(locked(projectId, username), boardId);

        List<BlackboardElement> placed = board.getElements().stream()
                .filter(e -> e.getRow() != null && e.getCol() != null)
                .collect(Collectors.toList());

        if (placed.isEmpty()) {
            // Nothing to fit around — just reset to the original default size.
            boards.setBounds(board, 0, DEFAULT_SIZE - 1, 0, DEFAULT_SIZE - 1);
            return BlackboardDto.from(board);
        }

        int tightMinRow = placed.stream().mapToInt(BlackboardElement::getRow).min().getAsInt();
        int tightMaxRow = placed.stream().mapToInt(e -> e.getRow() + e.getHeight() - 1).max().getAsInt();
        int tightMinCol = placed.stream().mapToInt(BlackboardElement::getCol).min().getAsInt();
        int tightMaxCol = placed.stream().mapToInt(e -> e.getCol() + e.getWidth() - 1).max().getAsInt();

        int[] rowBounds = expandToMinimum(tightMinRow, tightMaxRow, DEFAULT_SIZE);
        int[] colBounds = expandToMinimum(tightMinCol, tightMaxCol, DEFAULT_SIZE);
        boards.setBounds(board, rowBounds[0], rowBounds[1], colBounds[0], colBounds[1]);
        return BlackboardDto.from(board);
    }

    // Grows a [min, max] range symmetrically around its own center until it
    // reaches at least `minSize` cells, without ever making it smaller than
    // the tight fit that was passed in. Elements never move — only the
    // board's bounds change, so any extra cells from this padding always
    // land as empty space around what's already placed.
    private int[] expandToMinimum(int min, int max, int minSize) {
        int currentSize = max - min + 1;
        if (currentSize >= minSize) {
            return new int[] { min, max };
        }
        int deficit = minSize - currentSize;
        int padBefore = deficit / 2;
        int padAfter = deficit - padBefore;
        return new int[] { min - padBefore, max + padAfter };
    }

    // --- internal helpers ---

    private Project locked(Long projectId, String username) {
        Project project = projectService.getProjectAndVerifyMembership(projectId, username);
        boards.lock(project);
        return project;
    }

    /** Uploads process the file before taking the lock, so the element may have changed meanwhile. */
    private void lockAndReload(Project project, BlackboardElement element) {
        boards.lock(project);
        try {
            em.refresh(element);
        } catch (EntityNotFoundException deleted) {
            throw new NotFoundException("Element not found");
        }
    }

    private Blackboard board(Project project, Long boardId) {
        if (boardId == null) return boards.main(project);
        return boards.find(project, boardId).orElseThrow(() -> new NotFoundException("Blackboard not found"));
    }

    /** Flushes first, so the DTO and the live update carry the new version. */
    private BlackboardElementDto saved(BlackboardElement element) {
        elementRepository.flush();
        live.elementSaved(element);
        return BlackboardElementDto.from(element);
    }

    private ProjectMember resolveMember(Project project, String username) {
        return project.getMembers().stream()
                .filter(m -> !m.isPlaceholder() && m.getUser().getUsername().equals(username))
                .findFirst()
                .orElseThrow(() -> new ForbiddenOperationException("Not a member of this project"));
    }

    private BlackboardElement getElementOrThrow(Project project, Long elementId) {
        return elementRepository.findInProject(elementId, project.getId())
                .orElseThrow(() -> new NotFoundException("Element not found"));
    }

    private boolean canDelete(Project project, BlackboardElement element, String username) {
        boolean isCreator = element.getCreator() != null
                && !element.getCreator().isPlaceholder()
                && element.getCreator().getUser().getUsername().equals(username);
        boolean isLeader = project.getWorkGroup().getLeader().getUsername().equals(username);
        return isCreator || isLeader;
    }

    // Checks bounds against the board's current size and rejects any overlap
    // with a sibling element. excludeElementId is passed (non-null) on
    // move/resize so an element doesn't collide with its own previous
    // position.
    private void validatePlacement(
            Blackboard board, int row, int col, int width, int height, Long excludeElementId) {

        if (row < board.getMinRow()
                || col < board.getMinCol()
                || row + height - 1 > board.getMaxRow()
                || col + width - 1 > board.getMaxCol()) {
            throw new ConflictException("Element does not fit within the blackboard bounds");
        }

        for (BlackboardElement other : board.getElements()) {
            if (other.getRow() == null || other.getCol() == null) {
                continue; // shelf elements don't count
            }
            if (excludeElementId != null && other.getId().equals(excludeElementId)) {
                continue;
            }
            boolean overlaps = !(col + width <= other.getCol()
                    || other.getCol() + other.getWidth() <= col
                    || row + height <= other.getRow()
                    || other.getRow() + other.getHeight() <= row);
            if (overlaps) {
                throw new ConflictException("Elements cannot overlap");
            }
        }
    }
}