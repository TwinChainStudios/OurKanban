package com.twinchainstudios.ourkanban.dto.domain.websockets;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Unsaved, short-lived state relayed between people looking at a project's boards: who is
 * there, their cursor, an element being dragged or resized, text being typed.
 * Clients fill the first block; the server sets the sender fields itself.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class BlackboardLiveMessage {

    public enum Kind { PRESENCE, CURSOR, GEOMETRY, TEXT, END, LEAVE }

    public Kind kind;
    public Long projectId;
    /** Random id of the browser tab, so a sender can ignore its own messages. */
    public String clientId;
    public Long blackboardId;
    public Long elementId;
    public Integer row;
    public Integer col;
    public Integer width;
    public Integer height;
    public Double x;
    public Double y;
    public String text;

    public Long userId;
    public String username;
}
