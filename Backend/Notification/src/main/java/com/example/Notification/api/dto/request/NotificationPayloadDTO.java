package com.example.Notification.api.dto.request;

import java.util.List;

public record NotificationPayloadDTO(
        String eventId,
        String eventTitle,
        String addedByUserEmail,
        String requesterEmail,
        String mediaTitle,
        String rejectionReason,
        String message,
        String actionUrl,
        String title,
        String actorName,
        List<String> previewMediaIds,
        String invoiceId,
        String amountDisplay,
        String dueInfo
) {
    public NotificationPayloadDTO(
            String eventId,
            String eventTitle,
            String addedByUserEmail,
            String requesterEmail,
            String mediaTitle,
            String rejectionReason,
            String message,
            String actionUrl
    ) {
        this(eventId, eventTitle, addedByUserEmail, requesterEmail, mediaTitle, rejectionReason,
                message, actionUrl, null, null, null, null, null, null);
    }
}