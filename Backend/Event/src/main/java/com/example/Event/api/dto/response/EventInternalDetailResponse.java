package com.example.Event.api.dto.response;

import lombok.Builder;

import java.util.List;

@Builder
public record EventInternalDetailResponse(
        String id,
        String title,
        String coverImageId,
        String visibility,
        String status,
        List<String> mediaIds
) {}