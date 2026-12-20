package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.Task;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "task_ext", indexes = @Index(columnList = "projectId"))
public class TaskExt {
    @Id public Long taskId;
    @OneToOne(fetch = FetchType.LAZY) @MapsId @JoinColumn(name = "task_id")
    @OnDelete(action = OnDeleteAction.CASCADE) public Task task;
    public Long projectId;
    public Long number;
    public Double position;
    public Double estimate;
    @Lob @Column(columnDefinition = "TEXT") public String customFields;
    public Instant completedAt;
    public boolean archived;
    public Instant createdAt = Instant.now();
    public Instant updatedAt = Instant.now();
}
