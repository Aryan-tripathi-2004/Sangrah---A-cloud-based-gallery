package com.example.Billing.infrastructure.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AuthUserResponse(
    AuthUserDataResponse data,
    String status,
    String message
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AuthUserDataResponse(
        String id,
        String email,
        String displayName,
        String createdAt,
        String bio,
        String avatarUrl
    ) {}
}
