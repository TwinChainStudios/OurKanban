package com.twinchainstudios.ourkanban.dto.domain.projects;

import com.twinchainstudios.ourkanban.model.domain.DashboardColumn;

/** A column without its tasks. */
public record ColumnInfo(Long id, String name, int position) {
    public static ColumnInfo from(DashboardColumn c) {
        return new ColumnInfo(c.getId(), c.getName(), c.getPosition());
    }
}
