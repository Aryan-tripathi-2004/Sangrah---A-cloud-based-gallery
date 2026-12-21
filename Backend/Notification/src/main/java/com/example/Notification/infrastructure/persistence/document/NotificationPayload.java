package com.example.Notification.infrastructure.persistence.document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationPayload {
    private String eventId;
    private String eventTitle;
    private String addedByUserEmail;
    private String requesterEmail;
    private String mediaTitle;
    private String rejectionReason;
    private String message;
    private String actionUrl;
    private String title;
    private String actorName;
    private List<String> previewMediaIds;
    private String invoiceId;
    private String amountDisplay;
    private String dueInfo;
}