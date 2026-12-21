package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiException;
import com.twinchainstudios.ourkanban.api.model.ColumnExt;
import com.twinchainstudios.ourkanban.model.domain.DashboardColumn;

/** Work-in-progress limits, enforced when the project enables them. */
final class ColumnWip {
    private ColumnWip() {}

    static void check(Views views, DashboardColumn target, int adding) {
        ColumnExt e = views.ext(target);
        if (e.wipLimit == null) return;
        if (!Boolean.TRUE.equals(views.settings(target.getProject()).get("wipLimitsEnabled"))) return;
        if (target.getTasks().size() + adding > e.wipLimit) {
            throw new ApiException(409, "wip_limit_reached", "Column \"" + target.getName() + "\" is at its WIP limit of " + e.wipLimit);
        }
    }
}
