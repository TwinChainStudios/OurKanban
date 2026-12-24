package com.twinchainstudios.ourkanban.dto.domain.websockets;

import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalLayout;

/**
 * Sent to /topic/users/{id}/personal-space, which only that user can read.
 *
 * PROJECTS: a project of theirs was added, removed or changed, so the personal space has to be read again.
 * LAYOUT:   they rearranged their personal board, here or in another tab. {@code layout} is null after a reset.
 */
public record PersonalUpdate(String type, PersonalLayout layout) {}
