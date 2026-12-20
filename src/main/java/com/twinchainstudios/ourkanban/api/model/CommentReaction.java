package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.*;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;

@Entity
@Table(name = "comment_reactions", uniqueConstraints = @UniqueConstraint(columnNames = {"comment_id", "memberId", "emoji"}))
public class CommentReaction {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
    @ManyToOne(fetch = FetchType.EAGER) @JoinColumn(name = "comment_id", insertable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE) private Comment commentRef;
    @Column(name = "comment_id") public Long commentId;
    public Long memberId;
    @Column(length = 64) public String emoji;
}
