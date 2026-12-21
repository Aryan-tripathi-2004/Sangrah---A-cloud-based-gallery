package com.example.Event.application.service.upload;

import com.example.Event.shared.enums.ApprovalStatus;

/**
 * Strategy contract for resolving media upload permission and initial moderation status
 * for a given actor within an event.
 */
public interface MediaUploadPermissionStrategy {

    boolean supports(UploadContext context);

    ApprovalStatus resolveStatus(UploadContext context);

    int order();
}
