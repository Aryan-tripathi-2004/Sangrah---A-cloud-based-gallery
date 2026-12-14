package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.response.activity.ActivityLogResponse;
import org.springframework.data.domain.Pageable;

import java.time.Instant;

public interface IActivityLogService {
    default ActivityLogResponse getActivityLogs(
            String userId,
            String filterPill,
            Instant startDate,
            Instant endDate,
            Pageable pageable,
            String search
    ) {
        return getActivityLogs(userId, filterPill, startDate, endDate, pageable, search, null, null, null);
    }

    default ActivityLogResponse getActivityLogs(
            String userId,
            String filterPill,
            Instant startDate,
            Instant endDate,
            Pageable pageable,
            String search,
            String eventId
    ) {
        return getActivityLogs(userId, filterPill, startDate, endDate, pageable, search, eventId, null, null);
    }

    ActivityLogResponse getActivityLogs(
            String userId,
            String filterPill,
            Instant startDate,
            Instant endDate,
            Pageable pageable,
            String search,
            String eventId,
            String action,
            String actorUserId
    );
}
