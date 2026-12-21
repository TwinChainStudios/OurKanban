package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.CommentReaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CommentReactionRepo extends JpaRepository<CommentReaction, Long> {
    List<CommentReaction> findByCommentIdIn(Collection<Long> ids);
    Optional<CommentReaction> findByCommentIdAndMemberIdAndEmoji(Long c, Long m, String e);
}
