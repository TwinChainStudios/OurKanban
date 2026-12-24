package com.twinchainstudios.ourkanban.api.model;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/** The zip of a theme. Apart from {@link ProjectTheme} so that listing themes does not load it. */
@Entity
@Table(name = "project_theme_packages")
public class ProjectThemePackage {
    @Id public Long themeId;
    @OneToOne(fetch = FetchType.LAZY) @MapsId @JoinColumn(name = "theme_id")
    @OnDelete(action = OnDeleteAction.CASCADE) public ProjectTheme theme;
    @Lob @Column(columnDefinition = "LONGBLOB") public byte[] data;
}
