package com.twinchainstudios.ourkanban.dto.domain.personal;

import java.util.List;

/** What the timeline needs to know about the tasks that is not in their live messages. */
public record PersonalDetailsResponse(List<TaskDetails> tasks, List<LabelInfo> labels, List<Long> doneColumnIds) {

    /** Only tasks with a label or a checklist are listed. */
    public record TaskDetails(Long id, List<Long> labelIds, Progress checklist) {}

    public record Progress(int total, int done) {}

    public record LabelInfo(Long id, Long projectId, String name, String color) {}
}
