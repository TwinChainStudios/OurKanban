package com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Ids of blackboards, or of the elements in a shelf, in their new order. */
public record ReorderRequest(@NotNull @Size(max = 5000) List<@NotNull Long> ids) {}
