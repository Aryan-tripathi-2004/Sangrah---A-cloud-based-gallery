package com.example.Event.application.service.interfaces;

import com.example.Event.api.dto.request.MediaModerationRequest;
import com.example.Event.api.dto.response.EventMediaModerationResponse;
import com.example.Event.shared.enums.ApprovalStatus;

/**
 * Service contract responsible exclusively for event media moderation approvals,
 * rejections, and approval status tracking.
 */
public interface IEventModerationService {

    EventMediaModerationResponse approveMedia(String eventId, String mediaId, String userId);

    EventMediaModerationResponse rejectMedia(String eventId, String mediaId, String reason, String userId);

    EventMediaModerationResponse moderateMedia(String eventId, String mediaId, MediaModerationRequest request, String userId);

    ApprovalStatus createMedia(
            String eventId,
            String mediaId,
            String uploaderUserId,
            boolean moderationEnabled,
            String fileName,
            String mimeType,
            String mediaType);

    default ApprovalStatus createMedia(String eventId, String mediaId, String uploaderUserId, boolean moderationEnabled) {
        return createMedia(eventId, mediaId, uploaderUserId, moderationEnabled, null, null, null);
    }

    ApprovalStatus getMediaStatus(String eventId, String mediaId);

    boolean isMediaApproved(String eventId, String mediaId);
}
