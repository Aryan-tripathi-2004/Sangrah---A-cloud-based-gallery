package com.example.Auth.application.service.interfaces;

/**
 * Dispatches account security notifications (email and in-app alerts).
 */
public interface IAccountNotificationService {

    void notifyAccountEvent(String userId, String email, String emailType, String subjectOrMessage);
}
