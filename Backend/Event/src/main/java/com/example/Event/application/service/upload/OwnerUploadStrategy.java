package com.example.Event.application.service.upload;

import com.example.Event.shared.enums.ApprovalStatus;
import org.springframework.stereotype.Component;

/**
 * Event owners are always authorized to upload directly in approved state in both restrictive and permissive modes.
 */
@Component
public class OwnerUploadStrategy implements MediaUploadPermissionStrategy {

    @Override
    public boolean supports(UploadContext context) {
        return context.isOwner();
    }

    @Override
    public ApprovalStatus resolveStatus(UploadContext context) {
        return ApprovalStatus.APPROVED;
    }

    @Override
    public int order() {
        return 10;
    }
}
