package com.example.Auth.infrastructure.client.dto;

/**
 * Typed payload for internal EmailService dispatches from AuthService.
 */
public record InternalEmailRequest(
        String userId,
        String userEmail,
        String emailType,
        String body
) {}
