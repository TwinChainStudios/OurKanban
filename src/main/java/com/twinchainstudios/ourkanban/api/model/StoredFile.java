package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "stored_files", indexes = @Index(columnList = "projectId"))
public class StoredFile {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    public Long ownerUserId;
    public Long projectId;
    public String name;
    public String mimeType;
    public long size;
    @Column(length = 500) public String storagePath;
    @Column(length = 500) public String thumbnailPath;
    @Column(length = 64) public String sha256;
    public Instant createdAt = Instant.now();
    /** Exports and uploads waiting to be imported are deleted at this time; null for files that stay. */
    public Instant expiresAt;
}
