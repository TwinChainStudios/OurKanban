package com.twinchainstudios.ourkanban.service.domain;

import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.service.ActivityService;
import com.twinchainstudios.ourkanban.api.service.LiveSync;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Tells open personal spaces when the list of projects they show has changed: one was created,
 * renamed, archived, moved or deleted, or someone joined or left a group. It follows the activity
 * log, which records those changes whether they come from the web app or the public API.
 */
@Component
public class PersonalSpaceNotifier {

    private static final Set<String> IGNORED = Set.of("project.exported", "project.template_saved",
            // The group is deleted later, by a job that sends its own notice.
            "workgroup.deleted");

    private final ActivityService activity;
    private final WorkGroupRepository workGroups;
    private final UserRepository users;
    private final LiveSync live;
    private final TransactionTemplate tx;

    public PersonalSpaceNotifier(ActivityService activity, WorkGroupRepository workGroups, UserRepository users,
                                 LiveSync live, PlatformTransactionManager transactions) {
        this.activity = activity;
        this.workGroups = workGroups;
        this.users = users;
        this.live = live;
        // Listeners run right after the change commits, when its own transaction can't be used any more.
        this.tx = new TransactionTemplate(transactions);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.tx.setReadOnly(true);
    }

    @PostConstruct
    void listen() {
        activity.addListener(this::onActivity);
    }

    private void onActivity(Map<String, Object> entry) {
        String event = (String) entry.get("event");
        boolean relevant = event.startsWith("project.") || event.startsWith("workgroup.") || event.startsWith("member.");
        if (!relevant || IGNORED.contains(event)) return;

        tx.executeWithoutResult(s -> {
            Set<Long> groupIds = new HashSet<>();
            groupIds.add(Ids.tryDec(Ids.WORKGROUP, (String) entry.get("workGroupId")));
            // A project that moved also concerns the group it left.
            if (event.equals("project.moved") && entry.get("changes") instanceof Map<?, ?> changes
                    && changes.get("workGroupId") instanceof Map<?, ?> group) {
                groupIds.add(Ids.tryDec(Ids.WORKGROUP, (String) group.get("from")));
            }

            Stream<User> members = groupIds.stream().filter(Objects::nonNull)
                    .flatMap(id -> workGroups.findById(id).stream())
                    .flatMap(g -> g.getUsers().stream());
            // Whoever left or was removed is no longer in the group.
            Stream<User> people = Stream.of(((Map<?, ?>) entry.get("actor")).get("userId"), ((Map<?, ?>) entry.get("subject")).get("id"))
                    .map(id -> Ids.tryDec(Ids.USER, (String) id)).filter(Objects::nonNull)
                    .flatMap(id -> users.findById(id).stream());
            live.personalProjectsChanged(Stream.concat(members, people).map(User::getId).distinct().toList());
        });
    }
}
