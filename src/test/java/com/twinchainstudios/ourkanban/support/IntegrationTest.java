package com.twinchainstudios.ourkanban.support;

import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.dto.domain.groups.CreateWorkGroupRequest;
import com.twinchainstudios.ourkanban.dto.domain.projects.CreateProjectRequest;
import com.twinchainstudios.ourkanban.model.auth.AuthProvider;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.model.domain.WorkGroup;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import com.twinchainstudios.ourkanban.repository.domain.DashboardColumnRepository;
import com.twinchainstudios.ourkanban.repository.domain.WorkGroupRepository;
import com.twinchainstudios.ourkanban.service.domain.ProjectService;
import com.twinchainstudios.ourkanban.service.domain.WorkGroupService;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Base class for tests that need the real Spring context and database (H2, see
 * src/test/resources/application.properties). Each test runs in a transaction that is
 * rolled back afterwards, so tests don't see each other's data.
 */
@SpringBootTest
@Transactional
public abstract class IntegrationTest {

    @Autowired protected EntityManager em;
    @Autowired protected UserRepository userRepository;
    @Autowired protected WorkGroupRepository workGroupRepository;
    @Autowired protected DashboardColumnRepository columnRepository;
    @Autowired protected WorkGroupService workGroupService;
    @Autowired protected ProjectService projectService;

    protected User createUser(String username) {
        User user = new User();
        user.setUsername(username);
        user.setEmail(username + "-" + java.util.UUID.randomUUID() + "@example.test");
        user.setPassword("{noop}unused");
        user.setProvider(AuthProvider.LOCAL);
        user.setEmailVerified(true);
        return userRepository.save(user);
    }

    /**
     * Creates a group led by {@code leader} with the given extra members, then one project
     * in it. Members are added before the project so every one of them gets a
     * ProjectMember row, exactly as happens across separate requests in production.
     */
    protected Long createProject(User leader, String projectName, User... members) {
        Long groupId = workGroupService
                .createWorkGroup(new CreateWorkGroupRequest(projectName + " group"), leader.getUsername())
                .id();
        WorkGroup group = workGroupRepository.findById(groupId).orElseThrow();
        for (User member : members) {
            workGroupService.addMember(group, member);
        }
        Long projectId = projectService
                .createProject(groupId, new CreateProjectRequest(projectName), leader.getUsername())
                .id();
        flushAndClear();
        return projectId;
    }

    protected Long firstColumnId(Long projectId) {
        return columnRepository.findByProjectIdOrderByPositionAscIdAsc(projectId).get(0).getId();
    }

    protected UserPrincipal principal(User user) {
        return new UserPrincipal(userRepository.findById(user.getId()).orElseThrow());
    }

    /** Writes pending changes and empties the persistence context, like a request boundary. */
    protected void flushAndClear() {
        em.flush();
        em.clear();
    }
}
