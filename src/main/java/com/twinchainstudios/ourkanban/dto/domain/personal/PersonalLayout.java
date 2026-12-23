package com.twinchainstudios.ourkanban.dto.domain.personal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Which project columns go in each column ("lane") of a personal board, and which are left out.
 * A column that is in neither, such as one created later, is placed by the web app.
 */
public record PersonalLayout(@NotNull @Size(min = 1, max = 500) List<@NotNull @Valid Lane> lanes,
                             @NotNull @Size(max = 5000) List<@NotNull Long> hidden) {

    /** {@code name} is null while the user hasn't chosen one. */
    public record Lane(@Size(max = 60) String name, @NotNull @Size(max = 5000) List<@NotNull Long> columnIds) {}
}
