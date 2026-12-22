package com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard;

import com.twinchainstudios.ourkanban.model.domain.Blackboard;
import jakarta.validation.constraints.Size;

/** Create or rename a board. When creating, a missing name gets a default one. */
public record BlackboardNameRequest(@Size(max = Blackboard.MAX_NAME_LENGTH) String name) {}
