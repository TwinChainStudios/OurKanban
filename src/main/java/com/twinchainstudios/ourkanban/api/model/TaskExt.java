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
    /** When this row was added, which can be long after the object was created. */
    public Instant createdAt = Instant.now();
    /** Last change to these extra fields. Read it through Views.updatedAt. */
    public Instant updatedAt = Instant.now();
}
