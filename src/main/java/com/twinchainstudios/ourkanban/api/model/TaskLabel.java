package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "task_labels", uniqueConstraints = @UniqueConstraint(columnNames = {"task_id", "label_id"}))
public class TaskLabel {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "task_id", insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Task taskRef;
    @Column(name = "task_id") public Long taskId;
    @ManyToOne(fetch = FetchType.EAGER) @JoinColumn(name = "label_id", insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Label labelRef;
    @Column(name = "label_id") public Long labelId;
}
