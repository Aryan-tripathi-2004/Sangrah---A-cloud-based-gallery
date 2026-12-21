package com.example.Auth.api.dto.response;

import com.example.Auth.api.dto.UserDTO;

import java.time.Instant;

/**
 * Immutable authentication token response.
 * Returned after successful login, registration, or account recovery check.
 */
public record AuthTokenResponse(
        String token,
        String refreshToken,
        UserDTO user,
        boolean recoveryRequired,
        Instant scheduledPurgeAt
) {
    public AuthTokenResponse(String token, String refreshToken, UserDTO user) {
        this(token, refreshToken, user, false, null);
    }
}
