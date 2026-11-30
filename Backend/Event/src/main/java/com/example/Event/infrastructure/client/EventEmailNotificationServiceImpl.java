package com.example.Event.infrastructure.client;

import com.example.Event.application.service.interfaces.IEmailNotificationService;
import com.example.Event.infrastructure.client.dto.EmailNotificationRequest;
import com.example.Event.shared.enums.NotificationType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Adapter encapsulating email template formatting and fault-tolerant delivery via EmailServiceClient.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventEmailNotificationServiceImpl implements IEmailNotificationService {

    private final EmailServiceClient emailServiceClient;

    @Override
    public void sendCollaboratorAddedEmail(String collaboratorEmail, String eventTitle, String ownerName) {
        sendSafely(new EmailNotificationRequest(
                collaboratorEmail,
                NotificationType.COLLABORATOR_ADDED,
                "Added as Collaborator: " + eventTitle,
                String.format(
                        "You have been added as a collaborator to the event '%s' by %s.",
                        eventTitle,
                        ownerName != null ? ownerName : "the event owner")));
    }

    @Override
    public void sendCollaboratorRemovedEmail(String collaboratorEmail, String eventTitle) {
        sendSafely(new EmailNotificationRequest(
                collaboratorEmail,
                NotificationType.NOTIFICATION,
                "Removed from Collaborator Access: " + eventTitle,
                String.format(
                        "You have been removed as a collaborator from the event '%s'. You will no longer be able to access collaborator-only actions or content for this event.",
                        eventTitle)));
    }

    @Override
    public void sendAccessRequestEmail(String ownerEmail, String eventTitle, String requesterEmail) {
        sendSafely(new EmailNotificationRequest(
                ownerEmail,
                NotificationType.ACCESS_REQUEST,
                "New Access Request: " + eventTitle,
                String.format(
                        "User %s has requested access to your event '%s'. Please review the request in the application.",
                        requesterEmail,
                        eventTitle)));
    }

    @Override
    public void sendAccessApprovedEmail(String requesterEmail, String eventTitle) {
        sendSafely(new EmailNotificationRequest(
                requesterEmail,
                NotificationType.ACCESS_APPROVED,
                "Access Approved: " + eventTitle,
                "Your access request to the event '" + eventTitle + "' has been approved. You can now access the event and its resources."));
    }

    @Override
    public void sendAccessRejectedEmail(String requesterEmail, String eventTitle, String rejectionReason) {
        sendSafely(new EmailNotificationRequest(
                requesterEmail,
                NotificationType.ACCESS_REJECTED,
                "Access Request Denied: " + eventTitle,
                "Your access request to the event '" + eventTitle + "' has been denied. Reason: "
                        + (rejectionReason != null ? rejectionReason : "Request denied")));
    }

    @Override
    public void sendAccessRevokedEmail(String userEmail, String eventTitle) {
        sendSafely(new EmailNotificationRequest(
                userEmail,
                NotificationType.ACCESS_REVOKED,
                "Access Revoked: " + eventTitle,
                "Your access to the event '" + eventTitle + "' has been revoked. You will no longer be able to access this event and its resources."));
    }

    @Override
    public void sendMediaApprovedEmail(String uploaderEmail, String eventTitle, String mediaTitle) {
        sendSafely(new EmailNotificationRequest(
                uploaderEmail,
                NotificationType.MEDIA_APPROVED,
                "Media Approved: " + mediaTitle,
                String.format(
                        "Your media '%s' for event '%s' has been approved and is now visible in the gallery.",
                        mediaTitle,
                        eventTitle)));
    }

    @Override
    public void sendMediaRejectedEmail(String uploaderEmail, String eventTitle, String mediaTitle, String rejectionReason) {
        String resolvedReason = (rejectionReason == null || rejectionReason.isBlank())
                ? "No specific reason was provided by the event owner"
                : rejectionReason.trim();
        sendSafely(new EmailNotificationRequest(
                uploaderEmail,
                NotificationType.MEDIA_REJECTED,
                "Media Rejected: " + mediaTitle,
                String.format(
                        "Your media '%s' for event '%s' was not approved. Reason: %s",
                        mediaTitle,
                        eventTitle,
                        resolvedReason)));
    }

    private void sendSafely(EmailNotificationRequest payload) {
        try {
            log.info("Sending {} email to {}", payload.emailType(), payload.userEmail());
            emailServiceClient.sendEmail(payload);
        } catch (Exception e) {
            log.warn("Failed to send {} email: {}", payload.emailType(), e.getMessage());
        }
    }
}
