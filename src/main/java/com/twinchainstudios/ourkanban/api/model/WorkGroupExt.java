package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.WorkGroup;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

/** API-level fields of a working group, kept beside the core table. */
@Entity
@Table(name = "work_group_ext")
public class WorkGroupExt {
    @Id public Long workGroupId;
    @OneToOne(fetch = FetchType.LAZY) @MapsId @JoinColumn(name = "work_group_id")
    @OnDelete(action = OnDeleteAction.CASCADE) public WorkGroup workGroup;
    @Column(length = 2000) public String description;
    /** When this row was added, which can be long after the object was created. */
    public Instant createdAt = Instant.now();
    /** Last change to these extra fields. Read it through Views.updatedAt. */
    public Instant updatedAt = Instant.now();
}
