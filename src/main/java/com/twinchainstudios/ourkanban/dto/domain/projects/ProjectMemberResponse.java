package com.twinchainstudios.ourkanban.dto.domain.projects;


/** {@code placeholder} marks a temporary name: its userId is null and its username is only what to show. */
public record ProjectMemberResponse(Long id, Long userId, String username, String displayName, String profilePicture,
                                    boolean placeholder) {}
