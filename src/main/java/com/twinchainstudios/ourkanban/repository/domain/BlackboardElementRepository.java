package com.twinchainstudios.ourkanban.repository.domain;

import com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard.BlackboardPreviewElementDto;
import com.twinchainstudios.ourkanban.model.domain.BlackboardElement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface BlackboardElementRepository extends JpaRepository<BlackboardElement, Long> {

    @Query("select e from BlackboardElement e where e.id = :id and e.blackboard.project.id = :projectId")
    Optional<BlackboardElement> findInProject(Long id, Long projectId);

    /** Elements on any board that show the given board. */
    List<BlackboardElement> findByLinkedBlackboardId(Long blackboardId);

    /** Placed elements of every board of a project, reduced to what a miniature needs. */
    @Query("""
            select new com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard.BlackboardPreviewElementDto(
                e.id, e.blackboard.id, e.row, e.col, e.width, e.height, e.attachmentType,
                substring(e.textContent, 1, 120), e.imageUrl, e.pdfThumbnailUrl, e.linkUrl, e.linkedBlackboard.id, e.version)
            from BlackboardElement e
            where e.blackboard.project.id = :projectId and e.row is not null and e.col is not null
            order by e.id""")
    List<BlackboardPreviewElementDto> findPreviews(Long projectId);
}
