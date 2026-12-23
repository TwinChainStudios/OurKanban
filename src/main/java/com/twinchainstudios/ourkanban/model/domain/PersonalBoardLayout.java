package com.twinchainstudios.ourkanban.model.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

/** How a user arranged the columns of their projects on their personal board. */
@Entity
@Table(name = "personal_board_layouts")
public class PersonalBoardLayout {

    @Id
    private Long userId;

    /** A PersonalLayout as JSON. */
    @Lob
    @Column(columnDefinition = "TEXT", nullable = false)
    private String layout;

    protected PersonalBoardLayout() {
    }

    public PersonalBoardLayout(Long userId, String layout) {
        this.userId = userId;
        this.layout = layout;
    }

    public Long getUserId() {
        return userId;
    }

    public String getLayout() {
        return layout;
    }
}
