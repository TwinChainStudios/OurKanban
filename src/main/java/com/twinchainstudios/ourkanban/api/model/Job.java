package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "api_jobs", indexes = @Index(columnList = "userId"))
public class Job {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public Long userId;
    public String kind;
    public String status = "QUEUED";
    public double progress;
    @Lob @Column(columnDefinition = "TEXT") public String result;
    @Lob @Column(columnDefinition = "TEXT") public String error;
    public boolean cancelRequested;
    public Instant createdAt = Instant.now();
    public Instant finishedAt;
}
