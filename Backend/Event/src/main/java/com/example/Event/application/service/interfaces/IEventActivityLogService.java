package com.example.Event.application.service.interfaces;

import com.example.Event.api.dto.response.EventActivityLogResponse;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;

public interface IEventActivityLogService {
    void logActivity(EventActivityLogDocument document);

    Page<EventActivityLogResponse> getActivityLogs(
            String ownerUserId, String eventId, Instant startDate, Instant endDate, Pageable pageable);

    Page<EventActivityLogResponse> getEventActivities(String eventId, Integer page, Integer size);

    Page<EventActivityLogResponse> getEventActivities(String eventId, Pageable pageable);

    List<EventActivityLogResponse> getEventActivities(String eventId);
}
