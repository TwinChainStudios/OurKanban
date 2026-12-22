package com.twinchainstudios.ourkanban.repository.domain;

import com.twinchainstudios.ourkanban.model.domain.Blackboard;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface BlackboardRepository extends JpaRepository<Blackboard, Long> {

    List<Blackboard> findByProjectIdOrderById(Long projectId);

    Optional<Blackboard> findByIdAndProjectId(Long id, Long projectId);

    /**
     * Serializes blackboard writes of one project until the transaction ends. Holding it makes
     * overlap checks, the main-board rule and the order of live updates race-free.
     */
    @Query(value = "SELECT id FROM projects WHERE id = :projectId FOR UPDATE", nativeQuery = true)
    Long lockProject(Long projectId);
}
