package com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard;

import com.twinchainstudios.ourkanban.model.domain.BlackboardElement;

public class BlackboardElementDto {
    public Long id;
    public Long blackboardId;
    public Integer row;
    public Integer col;
    /** Sorts the shelf, then the id. Only meaningful while row and col are null. */
    public int shelfPosition;
    public int width;
    public int height;
    public String attachmentType;
    public String textContent;
    public String imageUrl;
    public String pdfUrl;
    public String pdfThumbnailUrl;
    public String pdfFileName;
    public String linkUrl;
    /** Target of a BLACKBOARD_REFERENCE. Only the id: the board itself is loaded separately. */
    public Long linkedBlackboardId;
    public Long creatorId;
    public String creatorName;
    public String creatorProfilePicture;
    public String createdAt;
    public Long version;

    public static BlackboardElementDto from(BlackboardElement e) {
        BlackboardElementDto dto = new BlackboardElementDto();
        dto.id = e.getId();
        dto.blackboardId = e.getBlackboard().getId();
        dto.row = e.getRow();
        dto.col = e.getCol();
        dto.shelfPosition = e.getShelfPosition();
        dto.width = e.getWidth();
        dto.height = e.getHeight();
        dto.attachmentType = e.getAttachmentType() !=null ? e.getAttachmentType().name() : "NONE";
        dto.textContent = e.getTextContent();
        dto.imageUrl = e.getImageUrl();
        dto.pdfUrl = e.getPdfUrl();
        dto.pdfThumbnailUrl = e.getPdfThumbnailUrl();
        dto.pdfFileName = e.getPdfFileName();
        dto.linkUrl = e.getLinkUrl();
        dto.linkedBlackboardId = e.getLinkedBlackboard() != null ? e.getLinkedBlackboard().getId() : null;
        dto.creatorId = e.getCreator() != null ? e.getCreator().getId() : null;
        dto.creatorName = e.getCreator() != null ? e.getCreator().getDisplayName() : null;
        dto.creatorProfilePicture = e.getCreator() != null ? e.getCreator().getProfilePicture() : null;
        dto.createdAt = e.getCreatedAt() != null ? e.getCreatedAt().toString() : null;
        dto.version = e.getVersion();
        return dto;
    }
}