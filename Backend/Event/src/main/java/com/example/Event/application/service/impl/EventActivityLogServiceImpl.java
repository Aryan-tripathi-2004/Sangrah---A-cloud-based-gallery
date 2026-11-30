package com.example.Event.application.service.impl;

import com.example.Event.api.dto.response.EventActivityLogResponse;
import com.example.Event.application.service.interfaces.IEventActivityLogService;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.mapper.EventActivityLogMapper;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import com.example.Event.infrastructure.persistence.repository.EventActivityLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventActivityLogServiceImpl implements IEventActivityLogService {

    private static final Pattern HEX_OBJECT_ID_PATTERN = Pattern.compile("^[0-9a-fA-F]{24}$");

    private final EventActivityLogRepository activityLogRepository;
    private final EventActivityLogMapper activityLogMapper;
    private final UserIntegrationService userIntegrationService;

    @Override
    public void logActivity(EventActivityLogDocument document) {
        if (document.getTimestamp() == null) {
            document.setTimestamp(Instant.now());
        }
        normalizeActorName(document);
        try {
            activityLogRepository.save(document);
            log.info("📋 [Event Activity] Logged {} for event {} by user {}",
                    document.getActionType(), document.getEventId(), document.getActorUserId());
        } catch (Exception ex) {
            log.error("⚠️ Failed to persist event activity log: {}", ex.getMessage(), ex);
        }
    }

    private void normalizeActorName(EventActivityLogDocument document) {
        String actorUserId = document.getActorUserId();
        if (actorUserId == null || actorUserId.isBlank()) {
            return;
        }
        String currentName = document.getActorName();
        boolean needsResolution = currentName == null
                || currentName.isBlank()
                || currentName.equals(actorUserId)
                || currentName.contains("@")
                || HEX_OBJECT_ID_PATTERN.matcher(currentName).matches();
        if (needsResolution) {
            document.setActorName(userIntegrationService.getUserDisplayName(actorUserId));
        }
    }

    @Override
    public Page<EventActivityLogResponse> getActivityLogs(
            String ownerUserId, String eventId, Instant startDate, Instant endDate, Pageable pageable) {
        Page<EventActivityLogDocument> docs;

        if (eventId != null && !eventId.isBlank()) {
            if (startDate != null && endDate != null) {
                docs = activityLogRepository.findByOwnerUserIdAndEventIdAndTimestampBetween(
                        ownerUserId, eventId, startDate, endDate, pageable);
            } else {
                docs = activityLogRepository.findByOwnerUserIdAndEventId(ownerUserId, eventId, pageable);
            }
        } else {
            if (startDate != null && endDate != null) {
                docs = activityLogRepository.findByOwnerUserIdAndTimestampBetween(
                        ownerUserId, startDate, endDate, pageable);
            } else {
                docs = activityLogRepository.findByOwnerUserId(ownerUserId, pageable);
            }
        }

        return docs.map(activityLogMapper::toResponse);
    }

    @Override
    public List<EventActivityLogResponse> getEventActivities(String eventId) {
        return activityLogMapper.toResponseList(activityLogRepository.findByEventIdOrderByTimestampDesc(eventId));
    }
}
