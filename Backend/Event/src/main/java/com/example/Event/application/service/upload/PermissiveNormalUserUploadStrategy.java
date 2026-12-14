package com.example.Event.application.service.upload;

import com.example.Event.shared.enums.ApprovalStatus;
import org.springframework.stereotype.Component;

/**
 * Resolves normal-user uploads in permissive mode once event visibility access has been verified.
 */
@Component
public class PermissiveNormalUserUploadStrategy implements MediaUploadPermissionStrategy {

    @Override
    public boolean supports(UploadContext context) {
        return !context.isOwner() && context.isPermissiveMode() && !context.isCollaborator();
    }

    @Override
    public ApprovalStatus resolveStatus(UploadContext context) {
        return ApprovalStatus.PENDING;
    }

    @Override
    public int order() {
        return 50;
    }
}
