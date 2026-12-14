package com.example.Auth.api.dto.response;

public record PublicProfileResponse(
        String userId,
        String username,
        String displayName,
        String bio,
        String avatarUrl,
        boolean isProfilePublic
) {}
