package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.ProjectMember;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "member_ext")
public class MemberExt {
    @Id public Long memberId;
    @OneToOne(fetch = FetchType.LAZY) @MapsId @JoinColumn(name = "member_id")
    @OnDelete(action = OnDeleteAction.CASCADE) public ProjectMember member;
    @Column(length = 500) public String avatarUrl;
    public Instant joinedAt = Instant.now();
}
