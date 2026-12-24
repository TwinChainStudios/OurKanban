package com.twinchainstudios.ourkanban.service.domain;

import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.Order;
import com.twinchainstudios.ourkanban.api.service.Diff;
import com.twinchainstudios.ourkanban.api.service.LiveSync;
import com.twinchainstudios.ourkanban.exception.ConflictException;
import com.twinchainstudios.ourkanban.exception.NotFoundException;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.Task;
import com.twinchainstudios.ourkanban.model.domain.TaskDrawer;
import com.twinchainstudios.ourkanban.repository.domain.TaskDrawerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Changes to the drawers of a project, for both the web app and the public API. Callers check who
 * may make them, validate the values and write the activity log, in the same transaction.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class TaskDrawerService {

    public static final int MAX_DRAWERS = 200;

    private final TaskDrawerRepository drawers;
    private final LiveSync live;

    public TaskDrawerService(TaskDrawerRepository drawers, LiveSync live) {
        this.drawers = drawers;
        this.live = live;
    }

    public List<TaskDrawer> list(Project p) {
        return drawers.findByProjectIdOrderByPositionAscIdAsc(p.getId());
    }

    public TaskDrawer find(Project p, Long id) {
        return drawers.findByIdAndProjectId(id, p.getId()).orElseThrow(() -> new NotFoundException("Drawer not found"));
    }

    /** Adds a drawer after the others. */
    public TaskDrawer create(Project p, String name, LocalDate startDate, LocalDate endDate) {
        List<TaskDrawer> current = list(p);
        if (current.size() >= MAX_DRAWERS) {
            throw new ConflictException("A project can have at most " + MAX_DRAWERS + " drawers");
        }
        TaskDrawer d = new TaskDrawer();
        d.setProject(p);
        d.setName(name.trim());
        d.setStartDate(startDate);
        d.setEndDate(endDate);
        d.setPosition(current.stream().mapToInt(TaskDrawer::getPosition).max().orElse(-1) + 1);
        drawers.saveAndFlush(d);
        p.getDrawers().add(d);
        changed(p);
        return d;
    }

    /** Sets everything, and returns what was different. */
    public Diff update(TaskDrawer d, String name, LocalDate startDate, LocalDate endDate) {
        Diff diff = new Diff();
        diff.put("name", d.getName(), name.trim());
        diff.put("startDate", text(d.getStartDate()), text(startDate));
        diff.put("endDate", text(d.getEndDate()), text(endDate));
        if (diff.isEmpty()) return diff;
        d.setName(name.trim());
        d.setStartDate(startDate);
        d.setEndDate(endDate);
        drawers.saveAndFlush(d);
        changed(d.getProject());
        return diff;
    }

    /** See {@link Order#by} for drawers that {@code ids} does not name. */
    public Diff reorder(Project p, List<Long> ids) {
        List<TaskDrawer> before = list(p);
        List<TaskDrawer> after = Order.by(before, TaskDrawer::getId, ids);
        Diff diff = new Diff();
        diff.put("drawerIds", publicIds(before), publicIds(after));
        if (diff.isEmpty()) return diff;
        for (int i = 0; i < after.size(); i++) after.get(i).setPosition(i);
        drawers.flush();
        changed(p);
        return diff;
    }

    /** Its tasks stay in the project, in no drawer. Returns how many there were. */
    public int delete(TaskDrawer d) {
        Project p = d.getProject();
        List<Task> inside = tasksIn(d);
        inside.forEach(t -> t.setDrawer(null));
        drawers.flush();
        p.getDrawers().remove(d);
        drawers.delete(d);
        drawers.flush();
        changed(p);
        return inside.size();
    }

    public List<Task> tasksIn(TaskDrawer d) {
        return d.getProject().getTasks().stream()
                .filter(t -> t.getDrawer() != null && Objects.equals(t.getDrawer().getId(), d.getId()))
                .toList();
    }

    private void changed(Project p) {
        live.drawersChanged(p.getId(), list(p));
    }

    private static String text(LocalDate date) {
        return date == null ? null : date.toString();
    }

    private static List<String> publicIds(List<TaskDrawer> list) {
        return list.stream().map(d -> Ids.enc(Ids.DRAWER, d.getId())).toList();
    }
}
