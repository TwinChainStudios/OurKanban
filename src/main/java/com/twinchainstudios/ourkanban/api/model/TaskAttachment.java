package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "task_attachments", indexes = @Index(columnList = "task_id"))
public class TaskAttachment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "task_id", insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Task taskRef;
    @Column(name = "task_id") public Long taskId;
    public Long fileId;
    @Column(length = 2000) public String url;
    public Long addedByUserId;
    public Instant createdAt = Instant.now();
}
