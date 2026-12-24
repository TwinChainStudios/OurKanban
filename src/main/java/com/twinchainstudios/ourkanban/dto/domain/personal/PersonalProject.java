package com.twinchainstudios.ourkanban.dto.domain.personal;

import com.twinchainstudios.ourkanban.dto.domain.projects.ColumnInfo;
import com.twinchainstudios.ourkanban.dto.domain.projects.DrawerInfo;
import com.twinchainstudios.ourkanban.dto.domain.projects.ProjectMemberResponse;

import java.util.List;

/** A project as shown in the personal space. {@code color} is null unless one was chosen for the project. */
public record PersonalProject(Long id, String name, String color, String workGroupName, List<ColumnInfo> columns,
                              List<DrawerInfo> drawers,
                              List<ProjectMemberResponse> members) {}
