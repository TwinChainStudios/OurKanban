package com.twinchainstudios.ourkanban.api.model;

import jakarta.persistence.*;
import java.time.Instant;

/** A one-time address to upload a file to, for callers that cannot send their token with the file. */
@Entity
@Table(name = "upload_links")
public class UploadLink {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @Column(unique = true, length = 64) public String tokenHash;
    public Long userId;
    public Long projectId;
    /** Who asked for it: the upload is made, and logged, as them. */
    public Long apiKeyId;
    public Long grantId;
    public String source;
    @Column(length = 200) public String agent;
    @Column(length = 500) public String name;
    public String mimeType;
    /** A big file to import, kept for a day, instead of a normal one. */
    public boolean forImport;
    public Instant expiresAt;
    public Instant usedAt;
}
