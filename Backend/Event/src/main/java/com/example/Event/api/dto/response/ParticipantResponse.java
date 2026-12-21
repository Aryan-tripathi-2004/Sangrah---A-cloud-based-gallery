package com.example.Event.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ParticipantResponse(
        String userId,
        String email,
        String displayName,
        String username,
        String avatarUrl,
        String role,
        List<String> permissions
) {
    public ParticipantResponse(String userId) {
        this(userId, null, null, null, null, "GUEST", null);
    }
}
