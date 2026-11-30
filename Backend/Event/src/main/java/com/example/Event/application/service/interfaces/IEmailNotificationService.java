package com.example.Event.application.service.interfaces;

/**
 * Application contract for sending Event domain email notifications.
 */
public interface IEmailNotificationService {

    void sendCollaboratorAddedEmail(String collaboratorEmail, String eventTitle, String ownerName);

    void sendCollaboratorRemovedEmail(String collaboratorEmail, String eventTitle);

    void sendAccessRequestEmail(String ownerEmail, String eventTitle, String requesterEmail);

    void sendAccessApprovedEmail(String requesterEmail, String eventTitle);

    void sendAccessRejectedEmail(String requesterEmail, String eventTitle, String rejectionReason);

    void sendAccessRevokedEmail(String userEmail, String eventTitle);

    void sendMediaApprovedEmail(String uploaderEmail, String eventTitle, String mediaTitle);

    void sendMediaRejectedEmail(String uploaderEmail, String eventTitle, String mediaTitle, String rejectionReason);
}
