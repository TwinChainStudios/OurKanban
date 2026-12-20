package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.auth.WorkGroupJoin;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "invitation_ext")
public class InvitationExt {
    @Id public Long joinId;
    @OneToOne(fetch = FetchType.LAZY) @MapsId @JoinColumn(name = "join_id")
    @OnDelete(action = OnDeleteAction.CASCADE) public WorkGroupJoin join;
    @Column(length = 2000) public String message;
    @Column(length = 2000) public String projectIds;
    public Instant expiresAt;
}
