package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.Project;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "project_ext")
public class ProjectExt {
    @Id public Long projectId;
    @OneToOne(fetch = FetchType.LAZY) @MapsId @JoinColumn(name = "project_id")
    @OnDelete(action = OnDeleteAction.CASCADE) public Project project;
    @Lob @Column(columnDefinition = "TEXT") public String description;
    public String color;
    public boolean archived;
    @Lob @Column(columnDefinition = "TEXT") public String settings;
    @Lob @Column(columnDefinition = "TEXT") public String customFields;
    /** The theme everyone sees in this project, or null for the normal look. */
    public Long activeThemeId;
    public long revision;
    public long nextTaskNumber = 1;
    /** When this row was added, which can be long after the object was created. */
    public Instant createdAt = Instant.now();
    /** Last change to these extra fields. Read it through Views.updatedAt. */
    public Instant updatedAt = Instant.now();
}
