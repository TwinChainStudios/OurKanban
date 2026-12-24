package com.twinchainstudios.ourkanban.dto.domain.personal;

import com.twinchainstudios.ourkanban.dto.domain.websockets.Evets.EventDto;
import com.twinchainstudios.ourkanban.dto.domain.websockets.Tasks.TaskDto;

import java.util.List;

/** Everything in a user's projects. {@code layout} is null until the user arranges their board. */
public record PersonalSpaceResponse(Long userId, List<PersonalProject> projects, List<TaskDto> tasks,
                                    List<EventDto> events, PersonalLayout layout) {}
