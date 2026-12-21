package com.example.Auth.api.dto.response;

public record UsernameAvailabilityResponse(
        boolean available,
        String normalizedUsername,
        String message
) {}
