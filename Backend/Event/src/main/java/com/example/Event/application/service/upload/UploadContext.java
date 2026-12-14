package com.example.Event.application.service.upload;

import com.example.Event.infrastructure.persistence.document.EventDocument;

/**
 * Immutable context passed through the media upload permission strategy chain.
 */
public record UploadContext(
        EventDocument event,
        String userId,
        EventDocument.EventCollaborator collaborator
) {

    public boolean isOwner() {
        return event != null
                && userId != null
                && !userId.isBlank()
                && userId.equals(event.getOwnerUserId());
    }

    public boolean isCollaborator() {
        return collaborator != null;
    }

    public boolean isRestrictiveMode() {
        return event != null && event.isModerationEnabled();
    }

    public boolean isPermissiveMode() {
        return !isRestrictiveMode();
    }

    public boolean canCollaboratorDirectUpload() {
        return collaborator != null && Boolean.TRUE.equals(collaborator.getCanDirectUpload());
    }

    public boolean canCollaboratorUploadWithModeration() {
        return collaborator != null && Boolean.TRUE.equals(collaborator.getCanUploadMedia());
    }
}
