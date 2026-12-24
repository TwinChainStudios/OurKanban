package com.twinchainstudios.ourkanban.dto.domain.projects;

import com.twinchainstudios.ourkanban.model.domain.TaskDrawer;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** Everything that can be set on a drawer. A missing date clears it. */
public record DrawerRequest(
        @NotBlank(message = "Drawer name is required")
        @Size(max = TaskDrawer.MAX_NAME_LENGTH, message = "Drawer name must be at most 80 characters")
        String name,
        LocalDate startDate,
        LocalDate endDate
) {
    @AssertTrue(message = "The end date must not be before the start date")
    public boolean isDateOrderValid() {
        return startDate == null || endDate == null || !endDate.isBefore(startDate);
    }
}
