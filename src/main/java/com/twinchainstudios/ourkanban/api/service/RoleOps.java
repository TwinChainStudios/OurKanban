package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiException;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.model.domain.Permission;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.model.domain.ProjectMember;
import com.twinchainstudios.ourkanban.model.domain.Role;
import com.twinchainstudios.ourkanban.repository.domain.PermissionRepository;
import com.twinchainstudios.ourkanban.repository.domain.RoleRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

/** Project roles: system roles (Admin, Member, Viewer) plus custom ones. */
@Service
public class RoleOps implements ApplicationRunner {

    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final TransactionTemplate tx;

    public RoleOps(RoleRepository roles, PermissionRepository permissions, TransactionTemplate tx) {
        this.roles = roles;
        this.permissions = permissions;
        this.tx = tx;
    }

    /** Makes sure every permission code has its row, so roles can reference it. */
    @Override
    public void run(ApplicationArguments args) {
        tx.executeWithoutResult(s -> Perms.CATALOG.forEach((code, description) -> {
            if (!permissions.existsByCode(code)) {
                Permission p = new Permission();
                p.setCode(code);
                p.setDescription(description);
                permissions.save(p);
                if (code.equals("THEME_MANAGE")) grantToEditors(p);
            }
        }));
    }

    /** Roles made before a permission existed: whoever could edit the blackboard gets it too. Runs once. */
    private void grantToEditors(Permission added) {
        for (Role r : roles.findAll()) {
            if (r.getPermissions().stream().anyMatch(p -> p.getCode().equals("BLACKBOARD_EDIT"))) r.getPermissions().add(added);
        }
    }

    public List<Role> list(Project p) {
        ensureSystemRoles(p);
        return roles.findAll().stream().filter(r -> r.getProject() != null && r.getProject().getId().equals(p.getId()))
                .sorted(Comparator.comparing(Role::getId)).toList();
    }

    public void ensureSystemRoles(Project p) {
        Set<String> existing = new HashSet<>();
        for (Role r : p.getRoles()) existing.add(r.getName());
        for (String name : List.of("Admin", "Member", "Viewer")) {
            if (existing.contains(name)) continue;
            Role r = new Role(name, p);
            setPermissions(r, Perms.SYSTEM_ROLES.get(name));
            roles.save(r);
            p.getRoles().add(r);
        }
    }

    public void setPermissions(Role r, Collection<String> codes) {
        Set<Permission> set = new HashSet<>();
        for (String code : codes) {
            if (!Perms.ALL.contains(code)) throw ApiException.invalid("permissions", "unknown", "contains an unknown permission: " + code);
            set.add(permissions.findByCode(code).orElseGet(() -> {
                Permission x = new Permission();
                x.setCode(code);
                x.setDescription(Perms.CATALOG.get(code));
                return permissions.save(x);
            }));
        }
        r.getPermissions().clear();
        r.getPermissions().addAll(set);
    }

    public Role find(Project p, String roleId, String field) {
        Long id = Ids.tryDec(Ids.ROLE, roleId);
        return roles.findById(id == null ? -1L : id).filter(r -> r.getProject().getId().equals(p.getId()))
                .orElseThrow(() -> field == null ? ApiException.notFound("Role") : ApiException.invalid(field, "not_found", "refers to a role that is not in this project"));
    }

    public void assign(ProjectMember m, Collection<Role> newRoles) {
        for (Role r : new ArrayList<>(m.getRoles())) r.getMembers().remove(m);
        m.getRoles().clear();
        for (Role r : newRoles) {
            m.getRoles().add(r);
            r.getMembers().add(m);
        }
    }

    public void delete(Role r) {
        for (ProjectMember m : new ArrayList<>(r.getMembers())) m.getRoles().remove(r);
        r.getMembers().clear();
        r.getProject().getRoles().remove(r);
        roles.delete(r);
    }
}
