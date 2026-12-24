package com.twinchainstudios.ourkanban.model.domain;

import java.util.*;

import com.twinchainstudios.ourkanban.model.auth.User;

import jakarta.persistence.*;

@Entity
@Table(
    name = "project_members",
    uniqueConstraints = {
        @UniqueConstraint(
            columnNames = {
                "user_id",
                "project_id"
            }
        )
    }
)
public class ProjectMember extends Timestamped {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne
    @JoinColumn(name = "project_id")
    private Project project;

    private String displayName;
    
    @Column(length = 500)
    private String profilePicture; // a URL (either "/uploads/avatars/..." or an external Google URL), or null

    public String getProfilePicture() {
        return profilePicture;
    }

    public void setProfilePicture(String profilePicture) {
        this.profilePicture = profilePicture;
    }

    @ManyToMany
    @JoinTable(
        name = "project_member_roles",
        joinColumns = @JoinColumn(name = "project_member_id"),
        inverseJoinColumns = @JoinColumn(name = "role_id")
    )
    private Set<Role> roles = new HashSet<>();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    /**
     * True for a temporary name: someone an imported project mentions who has no account here.
     * It can own tasks, comments and so on, but nobody is behind it, so {@link #getUser()} is null.
     */
    public boolean isPlaceholder() {
        return user == null;
    }

    /** The user's id, or null for a temporary name. Not called getUserId, which Spring Data would take for a column. */
    public Long accountId() {
        return user == null ? null : user.getId();
    }

    /** The username, or what a temporary name is called. */
    public String getName() {
        return user == null ? displayName : user.getUsername();
    }

    public boolean belongsTo(Long userId) {
        return user != null && user.getId().equals(userId);
    }

    public Project getProject() {
        return project;
    }

    public void setProject(Project project) {
        this.project = project;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public Set<Role> getRoles() {
        return roles;
    }

    public void setRoles(Set<Role> roles) {
        this.roles = roles;
    }
}