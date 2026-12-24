package com.twinchainstudios.ourkanban.api.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.twinchainstudios.ourkanban.api.core.*;
import com.twinchainstudios.ourkanban.api.service.Access;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalLayout;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalProject;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalSpaceResponse;
import com.twinchainstudios.ourkanban.service.domain.PersonalSpaceService;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The board where a user sees the columns of all their projects, arranged their own way. */
@RestController
@RequestMapping("/v1/me/personal-space")
@Transactional
public class PersonalSpaceApiController {

    private static final int MAX_LANES = 500, MAX_COLUMNS = 5000, MAX_NAME = 60;

    private final Access access;
    private final PersonalSpaceService space;

    public PersonalSpaceApiController(Access access, PersonalSpaceService space) {
        this.access = access;
        this.space = space;
    }

    /** One user's board spans all their projects, so a key limited to some of them cannot use it. */
    private String username() {
        ApiContext c = access.ctx();
        if (c.keyProjectIds != null || c.keyWorkGroupIds != null) throw ApiException.forbidden("This API key is restricted to some projects");
        return c.username;
    }

    @GetMapping
    @RequireScope("projects:read")
    public Map<String, Object> get() {
        return view(space.getSpace(username()));
    }

    @PutMapping("/layout")
    @RequireScope("projects:write")
    public Map<String, Object> saveLayout(@RequestBody(required = false) JsonNode body) {
        Patch b = new Patch(body);
        List<Patch> lanes = b.objList("lanes");
        if (lanes == null || lanes.isEmpty() || lanes.size() > MAX_LANES) throw ApiException.invalid("lanes", "size", "must have between 1 and " + MAX_LANES + " lanes");
        space.saveLayout(new PersonalLayout(
                lanes.stream().map(l -> new PersonalLayout.Lane(l.str("name", MAX_NAME), columns(l, "columnIds"))).toList(),
                columns(b, "hiddenColumnIds")), username());
        return view(space.getSpace(username()));
    }

    @DeleteMapping("/layout")
    @RequireScope("projects:write")
    public ResponseEntity<Void> resetLayout() {
        space.resetLayout(username());
        return ResponseEntity.noContent().build();
    }

    private static List<Long> columns(Patch b, String field) {
        List<Long> ids = Optional.ofNullable(b.ids(field, Ids.COLUMN)).orElse(List.of());
        if (ids.size() > MAX_COLUMNS) throw ApiException.invalid(field, "too_many", "can have at most " + MAX_COLUMNS + " columns");
        return ids;
    }

    private static List<String> columnIds(List<Long> ids) {
        return ids.stream().map(id -> Ids.enc(Ids.COLUMN, id)).toList();
    }

    private static Map<String, Object> view(PersonalSpaceResponse s) {
        PersonalLayout layout = s.layout();
        return J.obj(
                "projects", s.projects().stream().map(PersonalSpaceApiController::project).toList(),
                "layout", layout == null ? null : J.obj(
                        "lanes", layout.lanes().stream().map(l -> J.obj("name", l.name(), "columnIds", columnIds(l.columnIds()))).toList(),
                        "hiddenColumnIds", columnIds(layout.hidden())));
    }

    private static Map<String, Object> project(PersonalProject p) {
        return J.obj("id", Ids.enc(Ids.PROJECT, p.id()), "name", p.name(), "color", p.color(), "workGroupName", p.workGroupName(),
                "columns", p.columns().stream().map(c -> J.obj("id", Ids.enc(Ids.COLUMN, c.id()), "name", c.name(), "position", c.position())).toList());
    }
}
