package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "project_templates", indexes = @Index(columnList = "ownerUserId"))
public class ProjectTemplate {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public Long ownerUserId;
    public String name;
    @Column(length = 2000) public String description;
    @Lob @Column(columnDefinition = "TEXT") public String structure;
    public Instant createdAt = Instant.now();
}
