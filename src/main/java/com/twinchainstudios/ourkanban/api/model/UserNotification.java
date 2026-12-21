package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "user_notifications", indexes = @Index(columnList = "userId,createdAt"))
public class UserNotification {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public Long userId;
    public String kind;
    @Column(length = 500) public String title;
    @Column(length = 4000) public String body;
    public Long projectId;
    public String subjectType;
    public String subjectId;
    public boolean isRead;
    public Instant createdAt = Instant.now();
}
