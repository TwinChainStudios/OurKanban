package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.Project;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

/**
 * One uploaded theme of a project. Its package never changes: a new upload is a new row, so the
 * list of themes is also the history to go back to. The active one is {@link ProjectExt#activeThemeId}.
 */
@Entity
@Table(name = "project_themes", indexes = @Index(columnList = "project_id"))
public class ProjectTheme {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "project_id", insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Project projectRef;
    @Column(name = "project_id") public Long projectId;
    @Column(length = 100) public String name;
    @Column(length = 1000) public String description;
    public Long uploadedByMemberId;
    /** Kept as text too, so the history still says who it was after they leave the project. */
    public String uploadedByName;
    @Column(length = 64) public String sha256;
    public long size;
    public Instant createdAt = Instant.now();
    public Instant lastActivatedAt;
}
