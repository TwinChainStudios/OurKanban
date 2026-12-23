package com.twinchainstudios.ourkanban.api.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.J;
import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.model.domain.Blackboard;
import com.twinchainstudios.ourkanban.model.domain.DashboardColumn;
import com.twinchainstudios.ourkanban.model.domain.Project;
import com.twinchainstudios.ourkanban.repository.domain.BlackboardRepository;
import com.twinchainstudios.ourkanban.repository.domain.DashboardColumnRepository;
import com.twinchainstudios.ourkanban.repository.domain.ProjectRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.util.Map;
import java.util.Set;

/**
 * Logs successful changes made through the web app's REST endpoints to the activity log.
 * preHandle remembers what is about to change (names that a delete will remove),
 * the response advice keeps the returned body (ids of created objects), and
 * afterCompletion writes the entry once the request succeeded.
 */
@Component
public class LegacyAudit implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(LegacyAudit.class);
    static final String BODY = LegacyAudit.class.getName() + ".body";
    private static final String BEFORE = LegacyAudit.class.getName() + ".before";
    private static final Set<String> MUTATING = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final ActivityService activity;
    private final ProjectRepository projects;
    private final DashboardColumnRepository columns;
    private final BlackboardRepository boards;
    private final ObjectMapper mapper;

    public LegacyAudit(@Lazy ActivityService activity, ProjectRepository projects, DashboardColumnRepository columns,
                       BlackboardRepository boards, ObjectMapper mapper) {
        this.boards = boards;
        this.activity = activity;
        this.projects = projects;
        this.columns = columns;
        this.mapper = mapper;
    }

    /** Captures response bodies of the web app's controllers for the interceptor. */
    @ControllerAdvice(basePackages = "com.twinchainstudios.ourkanban.controller")
    public static class BodyCapture implements ResponseBodyAdvice<Object> {
        @Override
        public boolean supports(@NonNull MethodParameter returnType, @NonNull Class<? extends HttpMessageConverter<?>> converterType) {
            return true;
        }

        @Override
        public Object beforeBodyWrite(Object body, @NonNull MethodParameter returnType, @NonNull MediaType contentType,
                                      @NonNull Class<? extends HttpMessageConverter<?>> converterType,
                                      @NonNull ServerHttpRequest request, @NonNull ServerHttpResponse response) {
            if (request instanceof ServletServerHttpRequest s) s.getServletRequest().setAttribute(BODY, body);
            return body;
        }
    }

    private static String action(Object handler) {
        if (!(handler instanceof HandlerMethod hm)) return null;
        return hm.getBeanType().getSimpleName() + "." + hm.getMethod().getName();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> vars(HttpServletRequest req) {
        Object v = req.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        return v instanceof Map<?, ?> m ? (Map<String, String>) m : Map.of();
    }

    private static Long num(String s) {
        try { return s == null ? null : Long.parseLong(s); } catch (NumberFormatException e) { return null; }
    }

    @Override
    public boolean preHandle(@NonNull HttpServletRequest req, @NonNull HttpServletResponse res, @NonNull Object handler) {
        if (!MUTATING.contains(req.getMethod())) return true;
        try {
            Map<String, String> v = vars(req);
            Long projectId = num(v.get("projectId"));
            Project p = projectId == null ? null : projects.findById(projectId).orElse(null);
            String columnName = null;
            if ("DashboardColumnController.deleteColumn".equals(action(handler))) {
                columnName = columns.findById(num(v.get("columnIndex"))).map(DashboardColumn::getName).orElse(null);
            }
            String boardName = null;
            if (p != null && "BlackboardController.deleteBoard".equals(action(handler))) {
                boardName = boards.findByIdAndProjectId(num(v.get("boardId")), p.getId()).map(Blackboard::getName).orElse(null);
            }
            if (p != null) {
                req.setAttribute(BEFORE, J.obj("projectId", p.getId(), "workGroupId", p.getWorkGroup().getId(),
                        "projectName", p.getName(), "columnName", columnName, "boardName", boardName));
            }
        } catch (RuntimeException e) {
            log.debug("audit preHandle: {}", e.getMessage());
        }
        return true;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void afterCompletion(@NonNull HttpServletRequest req, @NonNull HttpServletResponse res, @NonNull Object handler, Exception ex) {
        if (ex != null || !MUTATING.contains(req.getMethod()) || res.getStatus() >= 300) return;
        String action = action(handler);
        if (action == null) return;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal user)) return;
        try {
            Map<String, String> v = vars(req);
            Map<String, Object> before = (Map<String, Object>) req.getAttribute(BEFORE);
            Object rawBody = req.getAttribute(BODY);
            Map<String, Object> body = rawBody == null ? Map.of() : mapper.convertValue(rawBody, Map.class);
            Long projectId = before == null ? null : (Long) before.get("projectId");
            Long groupId = before == null ? num(v.get("workGroupId")) : (Long) before.get("workGroupId");
            String projectName = before == null ? null : (String) before.get("projectName");
            Entry e = describe(action, v, body, before, projectId, groupId, projectName);
            if (e == null) return;
            ActivityService.Builder b = activity.event(e.event).actor(user.getId(), user.getUsername(), "WEB")
                    .subject(e.type, e.id, e.label).changes(e.diff).data(e.data);
            if (e.projectId != null) b.project(e.groupId, e.projectId);
            else if (e.groupId != null) b.workGroup(e.groupId);
            b.save();
        } catch (RuntimeException err) {
            log.warn("Could not record web action {}: {}", action, err.getMessage());
        }
    }

    private record Entry(String event, String type, String id, String label, Long groupId, Long projectId, Diff diff, Map<String, Object> data) {}

    private Entry describe(String action, Map<String, String> v, Map<String, Object> body, Map<String, Object> before,
                           Long projectId, Long groupId, String projectName) {
        Long bodyId = body.get("id") instanceof Number n ? n.longValue() : null;
        String elementId = v.get("elementId");
        String element = elementId == null ? null : Ids.enc(Ids.ELEMENT, num(elementId));
        return switch (action) {
            case "WorkGroupController.createWorkGroup" ->
                    new Entry("workgroup.created", "WORKGROUP", Ids.enc(Ids.WORKGROUP, bodyId), str(body.get("name")), bodyId, null, null, null);
            case "WorkGroupController.leaveWorkGroup" ->
                    new Entry("workgroup.member_left", "WORKGROUP", Ids.enc(Ids.WORKGROUP, num(v.get("id"))), null, num(v.get("id")), null, null, null);
            case "WorkGroupController.removeMember" ->
                    new Entry("workgroup.member_removed", "USER", Ids.enc(Ids.USER, num(v.get("userId"))), null, num(v.get("id")), null, null, null);
            case "ProjectController.createProject" ->
                    new Entry("project.created", "PROJECT", Ids.enc(Ids.PROJECT, bodyId), str(body.get("name")), num(v.get("workGroupId")), bodyId, null, null);
            case "ProjectController.deleteProject" ->
                    new Entry("project.deleted", "PROJECT", Ids.enc(Ids.PROJECT, projectId), projectName, groupId, null, null, J.obj("projectId", Ids.enc(Ids.PROJECT, projectId)));
            case "ProjectController.renameProject" -> {
                Diff d = new Diff();
                d.put("name", projectName, str(body.get("name")));
                yield new Entry("project.updated", "PROJECT", Ids.enc(Ids.PROJECT, projectId), str(body.get("name")), groupId, projectId, d, null);
            }
            case "DashboardColumnController.addColumn" ->
                    new Entry("column.created", "COLUMN", Ids.enc(Ids.COLUMN, bodyId), str(body.get("name")), groupId, projectId, null, null);
            case "DashboardColumnController.reorderColumns" ->
                    new Entry("column.reordered", "PROJECT", Ids.enc(Ids.PROJECT, projectId), projectName, groupId, projectId, null, null);
            case "DashboardColumnController.deleteColumn" ->
                    new Entry("column.deleted", "COLUMN", Ids.enc(Ids.COLUMN, num(v.get("columnIndex"))), before == null ? null : str(before.get("columnName")), groupId, projectId, null, null);
            case "ProjectMemberController.updateDisplayName" ->
                    new Entry("member.updated", "MEMBER", Ids.enc(Ids.MEMBER, num(v.get("memberId"))), str(body.get("displayName")), groupId, projectId, null,
                            J.obj("displayName", body.get("displayName")));
            case "BlackboardController.addElement" ->
                    new Entry("element.created", "ELEMENT", Ids.enc(Ids.ELEMENT, bodyId), label(body), groupId, projectId, null, null);
            case "BlackboardController.deleteElement" ->
                    new Entry("element.deleted", "ELEMENT", element, null, groupId, projectId, null, null);
            case "BlackboardController.updateGeometry", "BlackboardController.updateContent", "BlackboardController.updateImage",
                 "BlackboardController.uploadPdf", "BlackboardController.updateLink", "BlackboardController.unstageElement" ->
                    new Entry("element.updated", "ELEMENT", element, label(body), groupId, projectId, null,
                            J.obj("change", action.substring(action.indexOf('.') + 1)));
            case "BlackboardController.createBoard" ->
                    new Entry("blackboard.created", "BLACKBOARD", Ids.enc(Ids.BLACKBOARD, bodyId), str(body.get("name")), groupId, projectId, null, null);
            case "BlackboardController.deleteBoard" ->
                    new Entry("blackboard.deleted", "BLACKBOARD", Ids.enc(Ids.BLACKBOARD, num(v.get("boardId"))), before == null ? null : str(before.get("boardName")), groupId, projectId, null, null);
            case "BlackboardController.reorderBoards" ->
                    new Entry("blackboard.reordered", "PROJECT", Ids.enc(Ids.PROJECT, projectId), projectName, groupId, projectId, null, null);
            case "BlackboardController.reorderShelf" ->
                    new Entry("blackboard.updated", "BLACKBOARD", Ids.enc(Ids.BLACKBOARD, num(v.get("boardId"))), null, groupId, projectId, null,
                            J.obj("change", "reorderShelf"));
            case "BlackboardController.addRow", "BlackboardController.addColumn", "BlackboardController.shrinkToFit",
                 "BlackboardController.renameBoard", "BlackboardController.makeMainBoard" ->
                    new Entry("blackboard.updated", "BLACKBOARD", Ids.enc(Ids.BLACKBOARD, bodyId), str(body.get("name")), groupId, projectId, null,
                            J.obj("change", action.substring(action.indexOf('.') + 1), "edge", v.get("edge")));
            case "AuthController.updateUsername", "AuthController.updatePassword", "AuthController.uploadProfilePicture",
                 "AuthController.removeProfilePicture", "AuthController.refreshGoogleProfilePicture" -> {
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                UserPrincipal u = (UserPrincipal) auth.getPrincipal();
                yield new Entry("user.updated", "USER", Ids.enc(Ids.USER, u.getId()), u.getUsername(), null, null, null,
                        J.obj("change", action.substring(action.indexOf('.') + 1)));
            }
            default -> null;
        };
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    private static String label(Map<String, Object> el) {
        Object text = el.get("textContent");
        if (text instanceof String s && !s.isBlank()) return s.length() > 60 ? s.substring(0, 57) + "..." : s;
        Object type = el.get("attachmentType");
        return type == null ? "Element" : type.toString().toLowerCase() + " element";
    }
}
