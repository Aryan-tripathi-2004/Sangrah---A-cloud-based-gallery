package com.example.Event.api.dto.response;

import java.util.List;

public record UserEventMediaListResponse(
        List<UserEventMediaItemResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasMore
) {
}
