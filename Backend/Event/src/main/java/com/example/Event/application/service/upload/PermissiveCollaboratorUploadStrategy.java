package com.example.Event.application.service.upload;

import com.example.Event.shared.enums.ApprovalStatus;
import org.springframework.stereotype.Component;

/**
 * Resolves collaborator uploads in permissive mode ({@code moderationEnabled = false}):
 * direct-upload collaborators publish as APPROVED; all other collaborators upload to PENDING.
 */
@Component
public class PermissiveCollaboratorUploadStrategy implements MediaUploadPermissionStrategy {

    @Override
    public boolean supports(UploadContext context) {
        return !context.isOwner() && context.isPermissiveMode() && context.isCollaborator();
    }

    @Override
    public ApprovalStatus resolveStatus(UploadContext context) {
        return context.canCollaboratorDirectUpload()
                ? ApprovalStatus.APPROVED
                : ApprovalStatus.PENDING;
    }

    @Override
    public int order() {
        return 40;
    }
}
