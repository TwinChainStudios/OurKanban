package com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard;

import com.twinchainstudios.ourkanban.model.domain.Blackboard;

/** A board without its elements. */
public record BlackboardInfoDto(
        Long id,
        String name,
        boolean main,
        int minRow,
        int maxRow,
        int minCol,
        int maxCol,
        long revision,
        Long createdByUserId
) {
    public static BlackboardInfoDto from(Blackboard b) {
        return new BlackboardInfoDto(b.getId(), b.getName(), b.getId().equals(b.getProject().getMainBlackboard().getId()),
                b.getMinRow(), b.getMaxRow(), b.getMinCol(), b.getMaxCol(), b.getRevision(), b.getCreatedByUserId());
    }
}
