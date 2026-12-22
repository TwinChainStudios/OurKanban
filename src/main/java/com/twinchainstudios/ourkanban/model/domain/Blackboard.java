package com.twinchainstudios.ourkanban.model.domain;

import jakarta.persistence.*;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "blackboards", indexes = @Index(name = "idx_blackboards_project", columnList = "project_id"))
public class Blackboard {

    public static final int MAX_NAME_LENGTH = 80;
    public static final String DEFAULT_NAME = "Blackboard";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // A project has many boards. Databases created when it had only one carry a unique
    // index on this column; SchemaPatcher drops it at startup.
    @ManyToOne
    @JoinColumn(name = "project_id")
    private Project project;

    // The three columns below are filled with their default for boards that existed before
    // projects could have several (null name = DEFAULT_NAME, no board flagged = oldest is main).
    @Column(length = MAX_NAME_LENGTH)
    private String name;

    @Column(name = "main_board", nullable = false, columnDefinition = "BOOLEAN NOT NULL DEFAULT FALSE")
    private boolean main = false;

    /** Place in the project's list. Equal numbers (0 until someone reorders) fall back to the id. */
    @Column(nullable = false, columnDefinition = "INT NOT NULL DEFAULT 0")
    private int listPosition = 0;

    /** Bumped on every change to the board itself (name, main flag, bounds), not to its elements. */
    @Column(nullable = false, columnDefinition = "BIGINT NOT NULL DEFAULT 0")
    private long revision = 0;

    /** User who created the board; null for boards that predate this column. */
    private Long createdByUserId;

    // Absolute grid coordinates, inclusive on both ends. Growing the board
    // from any edge only ever changes these four bounds — it never touches
    // any element's row/col, since those are stored as absolute coordinates
    // rather than being relative to the board's current size. This keeps
    // "add a column on the left" a single-field update instead of a mass
    // rewrite of every element on the board.
    private int minRow = 0;
    private int maxRow = 5;
    private int minCol = 0;
    private int maxCol = 5;

    @OneToMany(mappedBy = "blackboard", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<BlackboardElement> elements = new ArrayList<>();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Project getProject() {
        return project;
    }

    public void setProject(Project project) {
        this.project = project;
    }

    public String getName() {
        return name == null || name.isBlank() ? DEFAULT_NAME : name;
    }

    public void setName(String name) {
        this.name = name;
    }

    /** The stored flag. Use {@link Project#getMainBlackboard()} to find a project's main board. */
    public boolean isMain() {
        return main;
    }

    public void setMain(boolean main) {
        this.main = main;
    }

    public int getListPosition() {
        return listPosition;
    }

    public void setListPosition(int listPosition) {
        this.listPosition = listPosition;
    }

    public long getRevision() {
        return revision;
    }

    public void bumpRevision() {
        this.revision++;
    }

    public Long getCreatedByUserId() {
        return createdByUserId;
    }

    public void setCreatedByUserId(Long createdByUserId) {
        this.createdByUserId = createdByUserId;
    }

    public int getMinRow() {
        return minRow;
    }

    public void setMinRow(int minRow) {
        this.minRow = minRow;
    }

    public int getMaxRow() {
        return maxRow;
    }

    public void setMaxRow(int maxRow) {
        this.maxRow = maxRow;
    }

    public int getMinCol() {
        return minCol;
    }

    public void setMinCol(int minCol) {
        this.minCol = minCol;
    }

    public int getMaxCol() {
        return maxCol;
    }

    public void setMaxCol(int maxCol) {
        this.maxCol = maxCol;
    }

    public List<BlackboardElement> getElements() {
        return elements;
    }

    public void setElements(List<BlackboardElement> elements) {
        this.elements = elements;
    }
}