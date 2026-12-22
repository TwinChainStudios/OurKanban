package com.twinchainstudios.ourkanban.api.web;

import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.model.TrashItem;
import com.twinchainstudios.ourkanban.api.repo.TrashRepo;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.Event;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.Task;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Restores anything in a project's trash (tasks, events, blackboards and their elements). */
@RestController
@RequestMapping("/v1/projects/{projectId}/trash")
@Transactional
public class TrashController {

    private final Access access;
    private final Views views;
    private final TrashRepo trash;
    private final TaskOps tasks;
    private final EventOps events;
    private final BlackboardController blackboard;

    public TrashController(Access access, Views views, TrashRepo trash, TaskOps tasks, EventOps events, BlackboardController blackboard) {
        this.access = access;
        this.views = views;
        this.trash = trash;
        this.tasks = tasks;
        this.events = events;
        this.blackboard = blackboard;
    }

    @PostMapping("/{trashId}/restore")
    @RequireScope("tasks:write")
    public ResponseEntity<Object> restore(@PathVariable String projectId, @PathVariable String trashId) {
        Project p = access.writable(projectId, "PROJECT_VIEW");
        TrashItem item = trash.findById(Ids.dec("trash", trashId)).filter(t -> t.projectId.equals(p.getId()))
                .orElseThrow(() -> ApiException.notFound("Trash item"));
        Map<String, Object> out;
        switch (item.type) {
            case "TASK" -> {
                access.ctx().requireScope("tasks:write");
                access.require(p, "TASK_CREATE");
                Task t = tasks.restore(p, item);
                out = views.task(t);
            }
            case "EVENT" -> {
                access.ctx().requireScope("events:write");
                access.require(p, "EVENT_CREATE");
                Event e = events.restore(p, item);
                out = views.event(e);
            }
            case "ELEMENT" -> {
                access.ctx().requireScope("blackboard:write");
                access.require(p, "BLACKBOARD_EDIT");
                out = views.element(blackboard.restore(p, item));
            }
            case "BLACKBOARD" -> {
                access.ctx().requireScope("blackboard:write");
                access.require(p, "BLACKBOARD_EDIT");
                out = views.blackboard(blackboard.restoreBoard(p, item));
            }
            default -> throw ApiException.conflict("This kind of item cannot be restored");
        }
        out.put("restoredFromId", Ids.enc(TasksController.prefix(item.type), item.originalId));
        return ResponseEntity.status(201).body(out);
    }

    @DeleteMapping("/{trashId}")
    @RequireScope("tasks:write")
    public ResponseEntity<Void> purge(@PathVariable String projectId, @PathVariable String trashId) {
        Project p = access.writable(projectId, "TASK_DELETE");
        TrashItem item = trash.findById(Ids.dec("trash", trashId)).filter(t -> t.projectId.equals(p.getId()))
                .orElseThrow(() -> ApiException.notFound("Trash item"));
        trash.delete(item);
        return ResponseEntity.noContent().build();
    }
}
