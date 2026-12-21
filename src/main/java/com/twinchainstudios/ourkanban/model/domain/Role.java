package com.twinchainstudios.ourkanban.model.domain;


import java.util.*;

import com.twinchainstudios.ourkanban.repository.domain.PermissionRepository;

import jakarta.persistence.*;


@Entity
@Table(name = "roles")
public class Role {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;

    @ManyToOne
    @JoinColumn(name = "project_id")
    private Project project;

    @ManyToMany
    @JoinTable(
        name = "role_permissions",
        joinColumns = @JoinColumn(name = "role_id"),
        inverseJoinColumns = @JoinColumn(name = "permission_id")
    ) 
    private Set<Permission> permissions = new HashSet<>();

    @ManyToMany(mappedBy = "roles")
    private Set<ProjectMember> members = new HashSet<>();

    protected Role() {
        // for JPA
    }

    public Role(String name, Project project) {
        this.name = name;
        this.project = project;
        
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Project getProject() {
        return project;
    }

    public void setProject(Project project) {
        this.project = project;
    }

    public Set<Permission> getPermissions() {
        return permissions;
    }

    public void setPermissions(Set<String> permissions, PermissionRepository permissionRepository) {
        Set<Permission> permissionEntities = new HashSet<>();
        for (String code : permissions) {
            Permission permission = permissionRepository.findByCode(code).orElse(null);
            if (permission != null) {
                permissionEntities.add(permission);
            }
        }
        this.permissions = permissionEntities;
    }

    public Set<ProjectMember> getMembers() {
        return members;
    }

    public void setMembers(Set<ProjectMember> members) {
        this.members = members;
    }
}