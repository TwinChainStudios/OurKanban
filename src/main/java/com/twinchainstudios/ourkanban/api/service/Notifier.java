package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.model.UserNotification;
import com.twinchainstudios.ourkanban.api.repo.NotificationRepo;
import org.springframework.stereotype.Service;

import java.util.Objects;

/** Writes items into users' inboxes. Never notifies people about their own actions. */
@Service
public class Notifier {

    private final NotificationRepo repo;

    public Notifier(NotificationRepo repo) {
        this.repo = repo;
    }

    public void notify(Long userId, Long actorId, String kind, String title, String body, Long projectId, String subjectType, String subjectId) {
        if (userId == null || Objects.equals(userId, actorId)) return;
        UserNotification n = new UserNotification();
        n.userId = userId;
        n.kind = kind;
        n.title = title == null ? null : title.substring(0, Math.min(500, title.length()));
        n.body = body == null ? null : body.substring(0, Math.min(4000, body.length()));
        n.projectId = projectId;
        n.subjectType = subjectType;
        n.subjectId = subjectId;
        repo.save(n);
    }
}
