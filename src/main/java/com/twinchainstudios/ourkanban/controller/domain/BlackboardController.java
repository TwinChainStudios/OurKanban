package com.twinchainstudios.ourkanban.controller.domain;

import com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard.*;
import com.twinchainstudios.ourkanban.dto.domain.projects.ReorderRequest;
import com.twinchainstudios.ourkanban.model.domain.GridEdge;
import com.twinchainstudios.ourkanban.service.domain.BlackboardService;
import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;
import java.util.List;

/**
 * /blackboards/{boardId}/... addresses one board; the older /blackboard/... paths address the
 * project's main board. Elements are addressed by id alone, whatever board they are on.
 */
@RestController
@RequestMapping("/projects/{projectId}")
public class BlackboardController {

    private final BlackboardService blackboardService;

    public BlackboardController(BlackboardService blackboardService) {
        this.blackboardService = blackboardService;
    }

    @GetMapping("/blackboards")
    public List<BlackboardSummaryDto> listBoards(@PathVariable Long projectId, Principal principal) {
        return blackboardService.listBoards(projectId, principal.getName());
    }

    @PostMapping("/blackboards")
    public BlackboardInfoDto createBoard(
            @PathVariable Long projectId, @Valid @RequestBody BlackboardNameRequest request, Principal principal) {
        return blackboardService.createBoard(projectId, principal.getName(), request);
    }

    @PostMapping("/blackboards/order")
    public ResponseEntity<Void> reorderBoards(
            @PathVariable Long projectId, @Valid @RequestBody ReorderRequest request, Principal principal) {
        blackboardService.reorderBoards(projectId, principal.getName(), request.ids());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/blackboards/{boardId}/shelf/order")
    public ResponseEntity<Void> reorderShelf(
            @PathVariable Long projectId, @PathVariable Long boardId,
            @Valid @RequestBody ReorderRequest request, Principal principal) {
        blackboardService.reorderShelf(projectId, boardId, principal.getName(), request.ids());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/blackboards/{boardId}")
    public BlackboardInfoDto renameBoard(
            @PathVariable Long projectId, @PathVariable Long boardId,
            @Valid @RequestBody BlackboardNameRequest request, Principal principal) {
        return blackboardService.renameBoard(projectId, boardId, principal.getName(), request);
    }

    @PostMapping("/blackboards/{boardId}/main")
    public BlackboardInfoDto makeMainBoard(
            @PathVariable Long projectId, @PathVariable Long boardId, Principal principal) {
        return blackboardService.makeMainBoard(projectId, boardId, principal.getName());
    }

    @DeleteMapping("/blackboards/{boardId}")
    public ResponseEntity<Void> deleteBoard(
            @PathVariable Long projectId, @PathVariable Long boardId, Principal principal) {
        blackboardService.deleteBoard(projectId, boardId, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping({"/blackboard", "/blackboards/{boardId}"})
    public BlackboardDto getBoard(
            @PathVariable Long projectId, @PathVariable(required = false) Long boardId, Principal principal) {
        return blackboardService.getBoard(projectId, boardId, principal.getName());
    }

    @PostMapping({"/blackboard/elements", "/blackboards/{boardId}/elements"})
    public BlackboardElementDto addElement(
            @PathVariable Long projectId,
            @PathVariable(required = false) Long boardId,
            @Valid @RequestBody CreateElementRequest request,
            Principal principal) {
        return blackboardService.addElement(projectId, boardId, principal.getName(), request);
    }

    @PatchMapping("/blackboard/elements/{elementId}/geometry")
    public BlackboardElementDto updateGeometry(
            @PathVariable Long projectId,
            @PathVariable Long elementId,
            @Valid @RequestBody UpdateGeometryRequest request,
            Principal principal) {
        return blackboardService.updateGeometry(projectId, elementId, principal.getName(), request);
    }

    @PatchMapping("/blackboard/elements/{elementId}/content")
    public BlackboardElementDto updateContent(
            @PathVariable Long projectId,
            @PathVariable Long elementId,
            @Valid @RequestBody UpdateContentRequest request,
            Principal principal) {
        return blackboardService.updateContent(projectId, elementId, principal.getName(), request);
    }

    @PostMapping("/blackboard/elements/{elementId}/image")
    public BlackboardElementDto updateImage(
            @PathVariable Long projectId,
            @PathVariable Long elementId,
            @RequestParam("file") MultipartFile file,
            Principal principal) {
        return blackboardService.updateImage(projectId, elementId, principal.getName(), file);
    }

    @DeleteMapping("/blackboard/elements/{elementId}")
    public ResponseEntity<Void> deleteElement(

            @PathVariable Long projectId, @PathVariable Long elementId, Principal principal) {
        blackboardService.deleteElement(projectId, elementId, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @PostMapping({"/blackboard/rows/{edge}", "/blackboards/{boardId}/rows/{edge}"})
    public BlackboardDto addRow(
            @PathVariable Long projectId, @PathVariable(required = false) Long boardId,
            @PathVariable GridEdge edge, Principal principal) {
        return blackboardService.addRow(projectId, boardId, principal.getName(), edge);
    }

    @PostMapping({"/blackboard/columns/{edge}", "/blackboards/{boardId}/columns/{edge}"})
    public BlackboardDto addColumn(
            @PathVariable Long projectId, @PathVariable(required = false) Long boardId,
            @PathVariable GridEdge edge, Principal principal) {
        return blackboardService.addColumn(projectId, boardId, principal.getName(), edge);
    }

    @PostMapping({"/blackboard/shrink-to-fit", "/blackboards/{boardId}/shrink-to-fit"})
    public BlackboardDto shrinkToFit(
            @PathVariable Long projectId, @PathVariable(required = false) Long boardId, Principal principal) {
        return blackboardService.shrinkToFit(projectId, boardId, principal.getName());
    }

    @PatchMapping("/blackboard/elements/{elementId}/unstage")
    public BlackboardElementDto unstageElement(
            @PathVariable Long projectId, @PathVariable Long elementId, Principal principal) {
        return blackboardService.unstageElement(projectId, elementId, principal.getName());
    }

    @PostMapping("/blackboard/elements/{elementId}/pdf")
    public BlackboardElementDto uploadPdf(
            @PathVariable Long projectId,
            @PathVariable Long elementId,
            @RequestParam("file") MultipartFile file,
            Principal principal) {
        return blackboardService.uploadPdf(projectId, elementId, principal.getName(), file);
    }

    @PatchMapping("/blackboard/elements/{elementId}/link")
    public BlackboardElementDto updateLink(
            @PathVariable Long projectId,
            @PathVariable Long elementId,
            @Valid @RequestBody UpdateLinkRequest request,
            Principal principal) {
        return blackboardService.updateLink(projectId, elementId, principal.getName(), request);
    }

    @GetMapping("/blackboard/link-preview")
    public LinkPreviewDto getLinkPreview(
            @PathVariable Long projectId,
            @RequestParam String url,
            Principal principal) {
        return blackboardService.getLinkPreview(projectId, principal.getName(), url);
    }
}