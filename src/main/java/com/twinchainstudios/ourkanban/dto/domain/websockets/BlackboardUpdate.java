package com.twinchainstudios.ourkanban.dto.domain.websockets;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard.BlackboardElementDto;
import com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard.BlackboardInfoDto;

import java.util.List;

/**
 * Sent to /topic/projects/{id}/blackboards after a blackboard change is committed.
 *
 * ELEMENT_SAVED    element (created or changed)
 * ELEMENT_DELETED  elementId
 * BOARDS_CHANGED   boards: the complete list, after a board is created, renamed, resized,
 *                  deleted or made main
 *
 * seq grows with every committed blackboard change of a project, so receivers can ignore a
 * message that arrives late.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BlackboardUpdate(
        String type,
        long seq,
        Long blackboardId,
        BlackboardElementDto element,
        Long elementId,
        List<BlackboardInfoDto> boards
) {}
