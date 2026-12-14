package com.example.Event.application.service.impl;

import com.example.Event.api.dto.response.EventActivityLogResponse;
import com.example.Event.application.service.interfaces.IEventActivityLogService;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.mapper.EventActivityLogMapper;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import com.example.Event.infrastructure.persistence.repository.EventActivityLogRepository;
import com.example.Event.shared.util.PaginationPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventActivityLogServiceImpl implements IEventActivityLogService {

    private static final Pattern HEX_OBJECT_ID_PATTERN = Pattern.compile("^[0-9a-fA-F]{24}$");
    private static final String DEFAULT_FALLBACK_ACTOR_NAME = "User";

    private final EventActivityLogRepository activityLogRepository;
    private final EventActivityLogMapper activityLogMapper;
    private final UserIntegrationService userIntegrationService;
    private final PaginationPolicy paginationPolicy;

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
        if (needsNameResolution(document.getActorName(), actorUserId)) {
            document.setActorName(userIntegrationService.getUserDisplayName(actorUserId));
        }
    }

    @Override
    public Page<EventActivityLogResponse> getActivityLogs(
            String ownerUserId, String eventId, Instant startDate, Instant endDate, Pageable pageable) {
        Pageable bounded = paginationPolicy.clamp(
                pageable,
                Sort.by(new Sort.Order(Sort.Direction.DESC, "timestamp"), Sort.Order.asc("_id")));
        Page<EventActivityLogDocument> docs;

        if (eventId != null && !eventId.isBlank()) {
            if (startDate != null && endDate != null) {
                docs = activityLogRepository.findByOwnerUserIdAndEventIdAndTimestampBetween(
                        ownerUserId, eventId, startDate, endDate, bounded);
            } else {
                docs = activityLogRepository.findByOwnerUserIdAndEventId(ownerUserId, eventId, bounded);
            }
        } else {
            if (startDate != null && endDate != null) {
                docs = activityLogRepository.findByOwnerUserIdAndTimestampBetween(
                        ownerUserId, startDate, endDate, bounded);
            } else {
                docs = activityLogRepository.findByOwnerUserId(ownerUserId, bounded);
            }
        }

        Map<String, UserIntegrationService.UserProfile> profiles = fetchProfilesBulk(docs.getContent());
        return docs.map(doc -> toEnrichedResponse(doc, profiles));
    }

    @Override
    public Page<EventActivityLogResponse> getEventActivities(String eventId, Integer page, Integer size) {
        return getEventActivities(eventId, paginationPolicy.resolveActivityPage(page, size));
    }

    @Override
    public Page<EventActivityLogResponse> getEventActivities(String eventId, Pageable pageable) {
        Pageable bounded = paginationPolicy.clamp(
                pageable,
                Sort.by(new Sort.Order(Sort.Direction.DESC, "timestamp"), Sort.Order.asc("_id")));
        Page<EventActivityLogDocument> docs = activityLogRepository.findByEventIdOrderByTimestampDesc(eventId, bounded);
        Map<String, UserIntegrationService.UserProfile> profiles = fetchProfilesBulk(docs.getContent());
        return docs.map(doc -> toEnrichedResponse(doc, profiles));
    }

    @Override
    public List<EventActivityLogResponse> getEventActivities(String eventId) {
        return getEventActivities(eventId, 0, null).getContent();
    }

    private Map<String, UserIntegrationService.UserProfile> fetchProfilesBulk(List<EventActivityLogDocument> docs) {
        Set<String> actorIds = new LinkedHashSet<>();
        for (EventActivityLogDocument doc : docs) {
            if (doc != null && doc.getActorUserId() != null && !doc.getActorUserId().isBlank()) {
                actorIds.add(doc.getActorUserId());
            }
        }
        return actorIds.isEmpty() ? Map.of() : userIntegrationService.getUserProfiles(actorIds);
    }

    private EventActivityLogResponse toEnrichedResponse(
            EventActivityLogDocument doc,
            Map<String, UserIntegrationService.UserProfile> profileCache) {
        if (doc == null) {
            return null;
        }
        String actorUserId = doc.getActorUserId();
        UserIntegrationService.UserProfile profile =
                (actorUserId != null && !actorUserId.isBlank()) ? profileCache.get(actorUserId) : null;
        String resolvedActorName = resolveDisplayActorName(doc.getActorName(), actorUserId, profile);
        String actorAvatarUrl = profile != null ? profile.avatarUrl() : null;
        String resolvedDetails = resolveModerationDetails(doc.getActionType(), doc.getDetails(), resolvedActorName);
        return activityLogMapper.toResponse(doc, resolvedActorName, actorAvatarUrl, resolvedDetails);
    }

    private String resolveDisplayActorName(
            String storedActorName,
            String actorUserId,
            UserIntegrationService.UserProfile profile) {
        if (profile != null && isMeaningfulDisplayName(profile.displayName(), actorUserId)) {
            return profile.displayName().trim();
        }
        if (isMeaningfulDisplayName(storedActorName, actorUserId)) {
            return storedActorName.trim();
        }
        if (profile != null && profile.displayName() != null && !profile.displayName().isBlank()
                && !"Unknown".equalsIgnoreCase(profile.displayName().trim())) {
            return profile.displayName().trim();
        }
        return (storedActorName != null && !storedActorName.isBlank())
                ? storedActorName.trim()
                : DEFAULT_FALLBACK_ACTOR_NAME;
    }

    private boolean isMeaningfulDisplayName(String candidate, String actorUserId) {
        if (needsNameResolution(candidate, actorUserId)) {
            return false;
        }
        String trimmed = candidate.trim();
        return !DEFAULT_FALLBACK_ACTOR_NAME.equalsIgnoreCase(trimmed) && !"Unknown".equalsIgnoreCase(trimmed);
    }

    private boolean needsNameResolution(String currentName, String actorUserId) {
        return currentName == null
                || currentName.isBlank()
                || currentName.equals(actorUserId)
                || currentName.contains("@")
                || HEX_OBJECT_ID_PATTERN.matcher(currentName.trim()).matches();
    }

    private String resolveModerationDetails(String actionType, String details, String resolvedActorName) {
        if (resolvedActorName == null || resolvedActorName.isBlank()) {
            return details;
        }
        if ("MEDIA_APPROVED".equalsIgnoreCase(actionType)
                && (details == null || details.isBlank() || "Media approved by moderator".equalsIgnoreCase(details.trim()))) {
            return "Media approved by " + resolvedActorName;
        }
        if ("MEDIA_REJECTED".equalsIgnoreCase(actionType)
                && details != null
                && details.startsWith("Media rejected: ")) {
            return "Media rejected by " + resolvedActorName + details.substring("Media rejected".length());
        }
        return details;
    }
}
