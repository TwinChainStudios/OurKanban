package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "task_dependencies", uniqueConstraints = @UniqueConstraint(columnNames = {"task_id", "blocked_by_id"}))
public class TaskDependency {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "task_id", insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Task taskRef;
    @Column(name = "task_id") public Long taskId;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "blocked_by_id", insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Task blocked_byRef;
    @Column(name = "blocked_by_id") public Long blockedById;
}
