package com.example.Event.application.service.upload;

import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.exception.ForbiddenOperationException;
import org.springframework.stereotype.Component;

/**
 * Denies uploads from non-collaborator users when event moderation is active (restrictive mode).
 */
@Component
public class RestrictiveNormalUserUploadStrategy implements MediaUploadPermissionStrategy {

    @Override
    public boolean supports(UploadContext context) {
        return !context.isOwner() && context.isRestrictiveMode() && !context.isCollaborator();
    }

    @Override
    public ApprovalStatus resolveStatus(UploadContext context) {
        throw new ForbiddenOperationException(
                "Upload forbidden: Uploads to this moderated event are restricted to owner and authorized collaborators.");
    }

    @Override
    public int order() {
        return 30;
    }
}
