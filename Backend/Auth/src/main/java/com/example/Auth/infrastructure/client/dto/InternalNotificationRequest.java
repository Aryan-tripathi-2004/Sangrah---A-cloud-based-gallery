package com.example.Auth.infrastructure.client.dto;

/**
 * Typed payload for internal NotificationService dispatches from AuthService.
 */
public record InternalNotificationRequest(
        String recipientUserId,
        String type,
        NotificationPayload payload
) {
    public record NotificationPayload(
            String message,
            String actionUrl
    ) {}
}
