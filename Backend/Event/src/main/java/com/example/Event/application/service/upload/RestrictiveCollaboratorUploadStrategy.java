package com.example.Event.application.service.upload;

import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.exception.ForbiddenOperationException;
import org.springframework.stereotype.Component;

/**
 * Resolves collaborator uploads when moderation is active (restrictive mode).
 * Checks {@code canDirectUpload} first (APPROVED), then {@code canUploadMedia} (PENDING),
 * and denies upload when neither permission is granted.
 */
@Component
public class RestrictiveCollaboratorUploadStrategy implements MediaUploadPermissionStrategy {

    @Override
    public boolean supports(UploadContext context) {
        return !context.isOwner() && context.isRestrictiveMode() && context.isCollaborator();
    }

    @Override
    public ApprovalStatus resolveStatus(UploadContext context) {
        if (context.canCollaboratorDirectUpload()) {
            return ApprovalStatus.APPROVED;
        }
        if (context.canCollaboratorUploadWithModeration()) {
            return ApprovalStatus.PENDING;
        }
        throw new ForbiddenOperationException(
                "Upload forbidden: Your collaborator permissions do not allow uploads to this event.");
    }

    @Override
    public int order() {
        return 20;
    }
}
