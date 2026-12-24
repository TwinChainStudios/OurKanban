package com.twinchainstudios.ourkanban.api.repo;

import com.twinchainstudios.ourkanban.api.model.ProjectTheme;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ProjectThemeRepo extends JpaRepository<ProjectTheme, Long> {
    List<ProjectTheme> findByProjectIdOrderByIdDesc(Long projectId);
    long countByProjectId(Long projectId);
}
