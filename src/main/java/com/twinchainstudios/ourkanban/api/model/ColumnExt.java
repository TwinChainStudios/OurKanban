package com.twinchainstudios.ourkanban.api.model;

import com.twinchainstudios.ourkanban.model.domain.DashboardColumn;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "column_ext")
public class ColumnExt {
    @Id public Long columnId;
    @OneToOne(fetch = FetchType.LAZY) @MapsId @JoinColumn(name = "column_id")
    @OnDelete(action = OnDeleteAction.CASCADE) public DashboardColumn column;
    public String color;
    public Integer wipLimit;
    public Boolean done;
    public long revision;
}
