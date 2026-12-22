package com.twinchainstudios.ourkanban.dto.domain.projects.Blackboard;

import com.twinchainstudios.ourkanban.model.domain.AttachmentType;

/**
 * One element of a board miniature. Field names match BlackboardElementDto so the web app can
 * apply the same live updates to both. A nested board is only an id here: a preview never
 * contains another preview, so its size does not depend on how deep boards are nested.
 */
public record BlackboardPreviewElementDto(
        Long id,
        Long blackboardId,
        Integer row,
        Integer col,
        int width,
        int height,
        AttachmentType attachmentType,
        String textContent,
        String imageUrl,
        String pdfThumbnailUrl,
        String linkUrl,
        Long linkedBlackboardId,
        Long version
) {
    public BlackboardPreviewElementDto {
        if (attachmentType == null) attachmentType = AttachmentType.NONE;
    }
}
