package com.twinchainstudios.ourkanban.api.transfer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.LongNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.twinchainstudios.ourkanban.api.core.Ids;
import com.twinchainstudios.ourkanban.api.core.J;
import com.twinchainstudios.ourkanban.api.model.*;
import com.twinchainstudios.ourkanban.api.repo.*;
import com.twinchainstudios.ourkanban.api.service.*;
import com.twinchainstudios.ourkanban.model.domain.*;
import com.twinchainstudios.ourkanban.repository.domain.ProjectMemberRepository;
import com.twinchainstudios.ourkanban.repository.domain.ProjectRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.*;

/** Gives what an imported project has under a temporary name to someone in the project. */
@Service
public class TemporaryNames {

    private final EntityManager em;
    private final ObjectMapper mapper;
    private final BlackboardOps blackboards;
    private final Views views;
    private final LiveSync live;
    private final ProjectRepository projects;
    private final ProjectMemberRepository members;
    private final CommentRepo comments;
    private final CommentReactionRepo reactions;
    private final AttendeeRepo attendees;
    private final AnnouncementRepo announcements;
    private final TrashRepo trash;

    public TemporaryNames(EntityManager em, ObjectMapper mapper, BlackboardOps blackboards, Views views, LiveSync live,
                          ProjectRepository projects, ProjectMemberRepository members, CommentRepo comments,
                          CommentReactionRepo reactions, AttendeeRepo attendees, AnnouncementRepo announcements, TrashRepo trash) {
        this.em = em;
        this.mapper = mapper;
        this.blackboards = blackboards;
        this.views = views;
        this.live = live;
        this.projects = projects;
        this.members = members;
        this.comments = comments;
        this.reactions = reactions;
        this.attendees = attendees;
        this.announcements = announcements;
        this.trash = trash;
    }

    /**
     * Everything done by, assigned to or mentioning {@code from} becomes {@code to}'s, and the
     * temporary name disappears. Dates of last change stay as they are. Returns how much was
     * passed on. Objects loaded before are stale afterwards.
     */
    public Map<String, Object> assign(Project project, ProjectMember from, ProjectMember to) {
        Long projectId = project.getId(), fromId = from.getId(), toId = to.getId();
        blackboards.lock(project); // nobody edits an element while its creator changes
        em.flush();
        List<Long> touched = em.createQuery("select t.id from Task t where t.assignee.id = :from or t.author.id = :from", Long.class)
                .setParameter("from", fromId).getResultList();

        int assigned = replace("update Task t set t.assignee.id = :to where t.assignee.id = :from", fromId, toId);
        int created = replace("update Task t set t.author.id = :to where t.author.id = :from", fromId, toId);
        int events = replace("update Event e set e.author.id = :to where e.author.id = :from", fromId, toId);
        int elements = replace("update BlackboardElement e set e.creator.id = :to where e.creator.id = :from", fromId, toId);
        int written = replace("update Comment c set c.authorMemberId = :to where c.authorMemberId = :from", fromId, toId);
        replace("update ChecklistItem i set i.assigneeMemberId = :to where i.assigneeMemberId = :from", fromId, toId);
        replace("update Announcement a set a.authorMemberId = :to where a.authorMemberId = :from", fromId, toId);
        em.createQuery("update ProjectTheme t set t.uploadedByMemberId = :to, t.uploadedByName = :name where t.uploadedByMemberId = :from")
                .setParameter("to", toId).setParameter("name", to.getDisplayName()).setParameter("from", fromId).executeUpdate();
        em.createQuery("update TaskAttachment a set a.addedByUserId = :user, a.addedByMemberId = :member where a.addedByMemberId = :from")
                .setParameter("user", to.accountId()).setParameter("member", to.isPlaceholder() ? toId : null).setParameter("from", fromId).executeUpdate();
        em.clear();

        List<Comment> all = comments.findByProjectId(projectId);
        for (Comment c : all) c.mentions = replaceId(c.mentions, fromId, toId);
        for (Announcement a : announcements.findByProjectIdOrderByIdDesc(projectId)) a.memberIds = replaceId(a.memberIds, fromId, toId);
        passOnReactions(all, fromId, toId);
        passOnAttendance(projectId, fromId, toId);
        passOnJson(projectId, fromId, toId);

        Project p = projects.findById(projectId).orElseThrow();
        ProjectMember gone = members.findById(fromId).orElseThrow();
        p.getMembers().remove(gone);
        views.dropExt(MemberExt.class, fromId);
        members.delete(gone);
        views.flushAndClear();
        for (Long id : touched) live.task(em.find(Task.class, id));
        return J.obj("tasksAssigned", assigned, "tasksCreated", created, "events", events, "comments", written, "blackboardElements", elements);
    }

    private int replace(String jpql, Long from, Long to) {
        return em.createQuery(jpql).setParameter("from", from).setParameter("to", to).executeUpdate();
    }

    private static String replaceId(String csv, Long from, Long to) {
        String old = from.toString();
        if (csv == null || !J.csv(csv).contains(old)) return csv;
        return J.joinCsv(J.csv(csv).stream().map(id -> id.equals(old) ? to.toString() : id).distinct().toList());
    }

    /** Both may have reacted the same way to a comment, which counts once. */
    private void passOnReactions(List<Comment> comments, Long from, Long to) {
        if (comments.isEmpty()) return;
        List<CommentReaction> given = reactions.findByCommentIdIn(comments.stream().map(c -> c.id).toList());
        Set<String> already = new HashSet<>();
        for (CommentReaction r : given) if (r.memberId.equals(to)) already.add(r.commentId + r.emoji);
        for (CommentReaction r : given) {
            if (!r.memberId.equals(from)) continue;
            if (already.contains(r.commentId + r.emoji)) reactions.delete(r);
            else r.memberId = to;
        }
    }

    /** Someone already invited keeps their own answer. */
    private void passOnAttendance(Long projectId, Long from, Long to) {
        List<Long> eventIds = em.createQuery("select e.id from Event e where e.project.id = :project", Long.class)
                .setParameter("project", projectId).getResultList();
        if (eventIds.isEmpty()) return;
        List<EventAttendee> invited = attendees.findByEventIdIn(eventIds);
        Set<Long> already = new HashSet<>();
        for (EventAttendee a : invited) if (a.memberId.equals(to)) already.add(a.eventId);
        for (EventAttendee a : invited) {
            if (!a.memberId.equals(from)) continue;
            if (already.contains(a.eventId)) attendees.delete(a);
            else a.memberId = to;
        }
    }

    /** Custom fields that hold a person, and what is in the trash, which can still be restored. */
    private void passOnJson(Long projectId, Long from, Long to) {
        for (TaskExt e : em.createQuery("select e from TaskExt e where e.projectId = :project and e.customFields like :id", TaskExt.class)
                .setParameter("project", projectId).setParameter("id", "%" + Ids.enc(Ids.MEMBER, from) + "%").getResultList()) {
            e.customFields = replaceInJson(e.customFields, from, to);
        }
        for (TrashItem item : trash.findByProjectIdOrderByIdDesc(projectId)) item.snapshot = replaceInJson(item.snapshot, from, to);
    }

    private String replaceInJson(String json, Long from, Long to) {
        if (json == null) return null;
        try {
            JsonNode root = mapper.readTree(json);
            return replaceIn(root, from, to) ? mapper.writeValueAsString(root) : json;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean replaceIn(JsonNode node, Long from, Long to) {
        TextNode oldId = TextNode.valueOf(Ids.enc(Ids.MEMBER, from)), newId = TextNode.valueOf(Ids.enc(Ids.MEMBER, to));
        boolean changed = false;
        if (node instanceof ArrayNode list) {
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).equals(oldId)) {
                    list.set(i, newId);
                    changed = true;
                } else {
                    changed |= replaceIn(list.get(i), from, to);
                }
            }
        } else if (node instanceof ObjectNode object) {
            for (String field : new ArrayList<>(object.propertyStream().map(Map.Entry::getKey).toList())) {
                JsonNode value = object.get(field);
                boolean rowId = field.equals("authorMemberId") && value.isIntegralNumber() && value.longValue() == from;
                if (value.equals(oldId) || rowId) {
                    object.set(field, rowId ? LongNode.valueOf(to) : newId);
                    changed = true;
                } else {
                    changed |= replaceIn(value, from, to);
                }
            }
        }
        return changed;
    }
}
