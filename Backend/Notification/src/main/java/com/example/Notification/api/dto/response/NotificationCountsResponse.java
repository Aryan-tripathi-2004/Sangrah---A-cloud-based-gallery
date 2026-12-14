package com.example.Notification.api.dto.response;

import java.util.Map;

public record NotificationCountsResponse(
        long totalCount,
        long unreadCount,
        Map<String, Long> categoryTotalCounts,
        Map<String, Long> categoryUnreadCounts
) {}
