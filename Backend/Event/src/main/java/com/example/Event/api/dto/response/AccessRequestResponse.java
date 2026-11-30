package com.example.Event.api.dto.response;

import com.example.Event.shared.enums.ApprovalStatus;

public record AccessRequestResponse(
        String requestId,
        String requesterUserId,
        String displayName,
        String avatarUrl,
        String message,
        ApprovalStatus status,
        String requestedAt
) {
    public AccessRequestResponse(
            String requestId,
            String requesterUserId,
            String displayName,
            String message,
            ApprovalStatus status,
            String requestedAt) {
        this(requestId, requesterUserId, displayName, null, message, status, requestedAt);
    }
}
