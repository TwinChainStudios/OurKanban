package com.twinchainstudios.ourkanban.dto.domain.projects;

import com.twinchainstudios.ourkanban.model.domain.TaskDrawer;

import java.time.LocalDate;

/** A drawer without its tasks. */
public record DrawerInfo(Long id, Long projectId, String name, int position, LocalDate startDate, LocalDate endDate) {
    public static DrawerInfo from(TaskDrawer d) {
        return new DrawerInfo(d.getId(), d.getProject().getId(), d.getName(), d.getPosition(), d.getStartDate(), d.getEndDate());
    }
}
