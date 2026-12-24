package com.twinchainstudios.ourkanban.model.domain;

import jakarta.persistence.*;

import java.time.LocalDate;

/**
 * A named set of tasks of a project, meant for sprints. A task is in one drawer or in none, and
 * keeps its column either way, so drawers never change where a task is on the board.
 */
@Entity
@Table(name = "task_drawers")
public class TaskDrawer extends Timestamped {

    public static final int MAX_NAME_LENGTH = 80;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    private int position;

    private LocalDate startDate;

    private LocalDate endDate;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Version
    private Long version;

    public Long getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public Project getProject() { return project; }
    public void setProject(Project project) { this.project = project; }
    public Long getVersion() { return version; }
}
