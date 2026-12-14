package com.example.Auth.application.service.impl;

import com.example.Auth.application.service.interfaces.IAccountNotificationService;
import com.example.Auth.infrastructure.client.EmailInternalClient;
import com.example.Auth.infrastructure.client.NotificationInternalClient;
import com.example.Auth.infrastructure.client.dto.InternalEmailRequest;
import com.example.Auth.infrastructure.client.dto.InternalNotificationRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Dispatches account security alerts to Notification and Email services via OpenFeign.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountNotificationServiceImpl implements IAccountNotificationService {

    private final NotificationInternalClient notificationClient;
    private final EmailInternalClient emailClient;

    @Override
    public void notifyAccountEvent(String userId, String email, String emailType, String subjectOrMessage) {
        try {
            notificationClient.createNotification(new InternalNotificationRequest(
                    userId,
                    "SECURITY_ALERT",
                    new InternalNotificationRequest.NotificationPayload(subjectOrMessage, "/settings")));
        } catch (Exception ex) {
            log.warn("Failed sending security notification for user {}: {}", userId, ex.getMessage());
        }

        if (email != null && !email.isBlank()) {
            try {
                emailClient.sendEmail(new InternalEmailRequest(userId, email, emailType, subjectOrMessage));
            } catch (Exception ex) {
                log.warn("Failed sending security email ({}) to {}: {}", emailType, email, ex.getMessage());
            }
        }
    }
}
