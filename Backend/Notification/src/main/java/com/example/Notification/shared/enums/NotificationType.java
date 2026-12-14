package com.example.Notification.shared.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Represents the type of a notification across the Sangrah platform.
 */
public enum NotificationType {
    INFO,
    WARNING,
    ERROR,
    SUCCESS,
    COLLABORATOR_ADDED,
    COLLABORATOR_REMOVED,
    ACCESS_REQUEST,
    ACCESS_REQUEST_RECEIVED,
    ACCESS_APPROVED,
    ACCESS_REQUEST_APPROVED,
    ACCESS_REJECTED,
    ACCESS_REQUEST_REJECTED,
    ACCESS_REVOKED,
    MEDIA_UPLOADED,
    MEDIA_APPROVED,
    MEDIA_REJECTED,
    EVENT_UPDATED,
    EVENT_CREATED,
    EVENT_DELETED,
    EVENT_RESTORED,
    INVOICE_PAID,
    INVOICE_CREATED,
    PAYMENT_SUCCEEDED,
    PAYMENT_FAILED,
    STORAGE_THRESHOLD_REACHED,
    SECURITY_ALERT,
    PASSWORD_CHANGED,
    ACCOUNT_DELETION_SCHEDULED,
    ACCOUNT_RECOVERED,
    NOTIFICATION;

    @JsonCreator
    public static NotificationType fromString(String value) {
        if (value == null || value.isBlank()) {
            return INFO;
        }
        String normalized = value.trim();
        for (NotificationType type : values()) {
            if (type.name().equalsIgnoreCase(normalized)) {
                return type;
            }
        }
        return INFO;
    }

    @JsonValue
    public String toValue() {
        return name();
    }
}
