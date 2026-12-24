package com.twinchainstudios.ourkanban.dto.domain.groups;

/** @param hasTemporaryNames whether an import left names in it that nobody has been given yet */
public record ProjectCapsuleResponse(Long id, String name, Long workGroupId, boolean isLeader, boolean hasTemporaryNames) {
    public ProjectCapsuleResponse(Long id, String name, Long workGroupId, boolean isLeader) {
        this(id, name, workGroupId, isLeader, false);
    }
}