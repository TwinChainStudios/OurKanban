package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "checklist_items", indexes = @Index(columnList = "task_id"))
public class ChecklistItem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "task_id", insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Task taskRef;
    @Column(name = "task_id") public Long taskId;
    @Column(length = 1000) public String text;
    public boolean done;
    public int position;
    public Long assigneeMemberId;
}
