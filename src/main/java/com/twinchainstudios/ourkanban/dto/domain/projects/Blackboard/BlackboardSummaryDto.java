package com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard;

import java.util.List;

/** A board plus the placed elements its miniature draws. */
public record BlackboardSummaryDto(BlackboardInfoDto info, List<BlackboardPreviewElementDto> elements) {}
