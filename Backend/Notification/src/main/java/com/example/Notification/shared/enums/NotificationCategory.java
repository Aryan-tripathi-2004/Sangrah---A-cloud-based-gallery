package com.example.Notification.shared.enums;

import com.example.Notification.infrastructure.persistence.document.NotificationPayload;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum NotificationCategory {
    EVENT_UPDATES,
    ACCESS_REQUESTS,
    MEDIA_UPLOADS,
    BILLING_PAYMENTS,
    ACCOUNT_SECURITY;

    @JsonCreator
    public static NotificationCategory fromString(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        for (NotificationCategory category : values()) {
            if (category.name().equalsIgnoreCase(normalized)) {
                return category;
            }
        }
        return null;
    }

    @JsonValue
    public String toValue() {
        return name();
    }

    public static NotificationCategory resolve(NotificationType type, NotificationPayload payload) {
        if (type == null) {
            return EVENT_UPDATES;
        }
        return switch (type) {
            case ACCESS_REQUEST, ACCESS_REQUEST_RECEIVED,
                 ACCESS_APPROVED, ACCESS_REQUEST_APPROVED,
                 ACCESS_REJECTED, ACCESS_REQUEST_REJECTED,
                 ACCESS_REVOKED -> ACCESS_REQUESTS;
            case MEDIA_UPLOADED, MEDIA_APPROVED, MEDIA_REJECTED -> MEDIA_UPLOADS;
            case INVOICE_CREATED, INVOICE_PAID, PAYMENT_SUCCEEDED,
                 PAYMENT_FAILED, STORAGE_THRESHOLD_REACHED -> BILLING_PAYMENTS;
            case SECURITY_ALERT, PASSWORD_CHANGED,
                 ACCOUNT_DELETION_SCHEDULED, ACCOUNT_RECOVERED -> ACCOUNT_SECURITY;
            case COLLABORATOR_ADDED, COLLABORATOR_REMOVED,
                 EVENT_UPDATED, EVENT_CREATED, EVENT_DELETED, EVENT_RESTORED -> EVENT_UPDATES;
            case INFO, WARNING, ERROR, SUCCESS, NOTIFICATION -> {
                if (payload != null && payload.getEventId() != null && !payload.getEventId().isBlank()) {
                    yield EVENT_UPDATES;
                }
                yield (type == NotificationType.WARNING || type == NotificationType.ERROR)
                        ? ACCOUNT_SECURITY
                        : EVENT_UPDATES;
            }
        };
    }
}
