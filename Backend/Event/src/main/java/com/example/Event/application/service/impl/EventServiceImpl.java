package com.example.Event.application.service.impl;

import com.example.Event.api.dto.request.EventRequest;
import com.example.Event.api.dto.request.EventSettingsRequest;
import com.example.Event.api.dto.request.EventUpdateRequest;
import com.example.Event.api.dto.response.EventActivityLogResponse;
import com.example.Event.api.dto.response.EventCreateResponse;
import com.example.Event.api.dto.response.EventDeleteResponse;
import com.example.Event.api.dto.response.EventResponse;
import com.example.Event.api.dto.response.EventSettingsResponse;
import com.example.Event.api.dto.response.EventSummaryResponse;
import com.example.Event.application.service.helper.EventDeletionTransactionHelper;
import com.example.Event.application.service.helper.EventMediaSupport;
import com.example.Event.application.service.helper.EventQueryExecutor;
import com.example.Event.application.service.interfaces.IEventActivityLogService;
import com.example.Event.application.service.interfaces.IEventCollaboratorService;
import com.example.Event.application.service.interfaces.IEventCoverService;
import com.example.Event.application.service.interfaces.IEventService;
import com.example.Event.infrastructure.client.MediaServiceClient;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.mapper.EventMapper;
import com.example.Event.infrastructure.persistence.document.EventAccessRequestDocument;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.document.EventMediaApprovalDocument;
import com.example.Event.infrastructure.persistence.document.OrphanedMediaLogDocument;
import com.example.Event.infrastructure.persistence.repository.EventAccessRequestRepository;
import com.example.Event.infrastructure.persistence.repository.EventMediaApprovalRepository;
import com.example.Event.infrastructure.persistence.repository.EventRepository;
import com.example.Event.infrastructure.persistence.repository.OrphanedMediaLogRepository;
import com.example.Event.shared.enums.AccessStatus;
import com.example.Event.shared.enums.ActivityVisibility;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.enums.EventScope;
import com.example.Event.shared.enums.EventStatus;
import com.example.Event.shared.enums.EventVisibility;
import com.example.Event.shared.exception.DomainValidationException;
import com.example.Event.shared.exception.ForbiddenOperationException;
import com.example.Event.shared.exception.ResourceNotFoundException;
import com.example.Event.shared.util.PaginationPolicy;
import com.example.Event.shared.util.PurgeWindowGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventServiceImpl implements IEventService {

    private final EventRepository eventRepository;
    private final EventMediaApprovalRepository eventMediaApprovalRepository;
    private final EventAccessRequestRepository eventAccessRequestRepository;
    private final OrphanedMediaLogRepository orphanedMediaLogRepository;
    private final MediaServiceClient mediaServiceClient;
    private final IEventCollaboratorService collaboratorService;
    private final IEventCoverService eventCoverService;
    private final EventMapper eventMapper;
    private final IEventActivityLogService activityLogService;
    private final EventMediaSupport mediaSupport;
    private final PurgeWindowGuard purgeWindowGuard;
    private final UserIntegrationService userIntegrationService;
    private final EventQueryExecutor eventQueryExecutor;
    private final EventDeletionTransactionHelper eventDeletionTransactionHelper;
    private final PaginationPolicy paginationPolicy;

    @Override
    public EventCreateResponse createEvent(EventRequest request, MultipartFile coverMedia, String userId) {
        validateCreatePayload(request);

        String preAssignedEventId = new ObjectId().toString();
        String coverMediaId = eventCoverService.uploadCover(preAssignedEventId, request.title(), coverMedia, userId);

        EventDocument event = eventMapper.toDocument(request);
        event.setId(preAssignedEventId);
        event.setOwnerUserId(userId);
        event.setEventDate(parseOptionalEventDate(request.eventDate()));
        event.setStatus(EventStatus.ACTIVE);
        event.setCoverImageId(coverMediaId);
        event.setModerationEnabled(request.moderationEnabledOrDefault());
        event.setActivityVisibility(request.resolvedActivityVisibility());
        Instant now = Instant.now();
        event.setCreatedAt(now);
        event.setUpdatedAt(now);

        EventDocument savedEvent;
        try {
            savedEvent = eventRepository.save(event);
            log.info("Event created successfully: {} with ID: {}", savedEvent.getTitle(), savedEvent.getId());
        } catch (Exception ex) {
            eventCoverService.compensateCoverUpload(coverMediaId, userId, true, preAssignedEventId);
            throw ex;
        }

        String actorName = userIntegrationService.getUserDisplayName(userId);
        activityLogService.logActivity(EventActivityLogDocument.builder()
                .eventId(savedEvent.getId())
                .eventTitle(savedEvent.getTitle())
                .ownerUserId(userId)
                .actorUserId(userId)
                .actorName(actorName)
                .actorRole("OWNER")
                .actionType("EVENT_CREATED")
                .details("Event created: " + savedEvent.getTitle())
                .timestamp(now)
                .build());

        if (coverMediaId != null && coverMedia != null) {
            activityLogService.logActivity(EventActivityLogDocument.builder()
                    .eventId(savedEvent.getId())
                    .eventTitle(savedEvent.getTitle())
                    .ownerUserId(userId)
                    .actorUserId(userId)
                    .actorName(actorName)
                    .actorRole("OWNER")
                    .actionType("COVER_UPLOADED")
                    .details("Cover photo uploaded")
                    .mediaId(coverMediaId)
                    .fileName(coverMedia.getOriginalFilename())
                    .mediaType("IMAGE")
                    .sizeBytes(coverMedia.getSize())
                    .signedSizeDeltaBytes(coverMedia.getSize())
                    .timestamp(now)
                    .build());
        }

        return eventMapper.toCreateResponse(savedEvent, "Event created successfully");
    }

    @Override
    public EventCreateResponse createEvent(EventRequest request, String userId) {
        return createEvent(request, null, userId);
    }

    @Override
    public List<EventSummaryResponse> getGlobalEvents(String userId) {
        return getEvents(userId, EventScope.GLOBAL, null, null, null, "newest", Pageable.unpaged()).getContent();
    }

    @Override
    public List<EventSummaryResponse> getMyEvents(String userId) {
        return getEvents(userId, EventScope.MY_EVENTS, null, null, null, "newest", Pageable.unpaged()).getContent();
    }

    @Override
    public Page<EventSummaryResponse> getMyEvents(String userId, Pageable pageable) {
        return getEvents(userId, EventScope.MY_EVENTS, null, null, null, "newest", pageable);
    }

    @Override
    public Page<EventSummaryResponse> getGlobalEvents(String userId, Pageable pageable) {
        return getEvents(userId, EventScope.GLOBAL, null, null, null, "newest", pageable);
    }

    @Override
    public Page<EventSummaryResponse> getGlobalEvents(String userId, EventVisibility visibility, Pageable pageable) {
        return getEvents(userId, EventScope.GLOBAL, visibility, null, null, "newest", pageable);
    }

    @Override
    public List<EventSummaryResponse> getCollaboratingEvents(String userId) {
        return getEvents(userId, EventScope.COLLABORATING, null, null, null, "newest", Pageable.unpaged()).getContent();
    }

    @Override
    public List<EventSummaryResponse> getDeletedEvents(String userId) {
        return getEvents(userId, EventScope.DELETED, null, null, null, "newest", Pageable.unpaged()).getContent();
    }

    @Override
    public Page<EventSummaryResponse> getPublicProfileEvents(String targetUserId, Integer page, Integer size) {
        Sort deterministicSort = Sort.by(
                new Sort.Order(Sort.Direction.DESC, "createdAt"),
                Sort.Order.asc("_id"));
        return getPublicProfileEvents(targetUserId, paginationPolicy.resolve(page, size, deterministicSort));
    }

    @Override
    public Page<EventSummaryResponse> getPublicProfileEvents(String targetUserId, Pageable pageable) {
        Sort deterministicSort = Sort.by(
                new Sort.Order(Sort.Direction.DESC, "createdAt"),
                Sort.Order.asc("_id"));
        Pageable resolvedPageable = paginationPolicy.clamp(pageable, deterministicSort);
        if (!hasText(targetUserId) || !userIntegrationService.isUserProfilePublic(targetUserId)) {
            return Page.empty(resolvedPageable);
        }
        Page<EventDocument> pageResult = eventRepository
                .findByOwnerUserIdAndDeletedAtIsNullAndStatusNotAndVisibilityIn(
                        targetUserId,
                        EventStatus.DELETED,
                        List.of(EventVisibility.PUBLIC, EventVisibility.PROTECTED),
                        resolvedPageable);
        List<EventSummaryResponse> mapped = toSummaryList(pageResult.getContent(), null);
        return new PageImpl<>(mapped, resolvedPageable, pageResult.getTotalElements());
    }

    @Override
    public Page<EventActivityLogResponse> getEventActivity(String eventId, String userId, Integer page, Integer size) {
        EventDocument event = findEventEntity(eventId);
        ActivityVisibility policy = event.resolvedActivityVisibility();
        boolean isOwner = isOwner(event, userId);
        boolean isCollab = isDocumentCollaborator(event, userId);

        boolean allowed = switch (policy) {
            case OWNER_ONLY -> isOwner;
            case OWNER_AND_COLLABORATORS -> isOwner || isCollab;
            case EVERYONE_WITH_ACCESS -> isOwner || isCollab
                    || event.getVisibility() == EventVisibility.PUBLIC
                    || (event.getVisibility() == EventVisibility.PROTECTED && hasText(userId) && isUserApproved(eventId, userId));
        };
        if (!allowed) {
            throw new ForbiddenOperationException("You do not have permission to view this event's activity log");
        }
        return activityLogService.getEventActivities(eventId, page, size);
    }

    @Override
    public Page<EventSummaryResponse> getEvents(
            String userId, EventScope scope, EventVisibility visibility,
            String accessStatus, String search, String sort, Integer page, Integer size) {
        Pageable resolved = paginationPolicy.resolve(page, size);
        return getEvents(userId, scope, visibility, accessStatus, search, sort, resolved);
    }

    @Override
    public Page<EventSummaryResponse> getEvents(
            String userId, EventScope scope, EventVisibility visibility,
            String accessStatus, String search, String sort, Pageable pageable) {
        EventQueryExecutor.EventQueryResult queryResult = eventQueryExecutor.executePagedQuery(
                userId, scope, visibility, accessStatus, search, sort, pageable);
        Page<EventDocument> docPage = queryResult.page();
        List<EventDocument> pageDocs = docPage.getContent();
        if (pageDocs.isEmpty()) {
            return pageable != null && pageable.isPaged()
                    ? new PageImpl<>(List.of(), docPage.getPageable(), docPage.getTotalElements())
                    : Page.empty();
        }

        boolean authenticated = hasText(userId);
        Map<String, String> requesterStatusMap = queryResult.requesterStatusMap();
        Map<String, EventMediaBreakdown> breakdowns = resolveMediaBreakdowns(pageDocs);
        List<EventSummaryResponse> mapped = pageDocs.stream()
                .map(event -> {
                    boolean isOwner = authenticated && userId.equals(event.getOwnerUserId());
                    String resolvedAccess = resolveUserAccessLabel(
                            event, userId, authenticated, isOwner, requesterStatusMap);
                    EventMediaBreakdown bd = breakdowns.getOrDefault(event.getId(), EventMediaBreakdown.ZERO);
                    return eventMapper.toSummaryWithAccess(
                            event,
                            resolvedAccess,
                            isOwner,
                            null,
                            bd.total(),
                            bd.photos(),
                            bd.videos());
                })
                .toList();

        if (pageable == null || pageable.isUnpaged()) {
            return new PageImpl<>(mapped);
        }
        return new PageImpl<>(mapped, docPage.getPageable(), docPage.getTotalElements());
    }

    private String resolveUserAccessLabel(
            EventDocument event, String userId, boolean authenticated,
            boolean isOwner, Map<String, String> requesterStatusMap) {
        if (isOwner) {
            return "OWNER";
        }
        if (authenticated && isDocumentCollaborator(event, userId)) {
            return "COLLABORATOR";
        }
        if (event.getVisibility() == EventVisibility.PUBLIC) {
            return "APPROVED";
        }
        return requesterStatusMap.getOrDefault(event.getId(), "NONE");
    }

    private record EventMediaBreakdown(long photos, long videos) {
        static final EventMediaBreakdown ZERO = new EventMediaBreakdown(0L, 0L);

        long total() {
            return photos + videos;
        }

        EventMediaBreakdown add(boolean isVideo, long count) {
            return isVideo
                    ? new EventMediaBreakdown(photos, videos + count)
                    : new EventMediaBreakdown(photos + count, videos);
        }
    }

    private List<EventSummaryResponse> toSummaryList(List<EventDocument> events, String viewerUserId) {
        Map<String, EventMediaBreakdown> breakdowns = resolveMediaBreakdowns(events);
        return events.stream()
                .map(event -> {
                    boolean isOwner = hasText(viewerUserId) && viewerUserId.equals(event.getOwnerUserId());
                    String status = isOwner ? "OWNER" : (event.getVisibility() == EventVisibility.PUBLIC ? "APPROVED" : "NONE");
                    EventMediaBreakdown bd = breakdowns.getOrDefault(event.getId(), EventMediaBreakdown.ZERO);
                    return eventMapper.toSummaryWithAccess(
                            event, status, isOwner, null, bd.total(), bd.photos(), bd.videos());
                })
                .toList();
    }

    private Map<String, EventMediaBreakdown> resolveMediaBreakdowns(List<EventDocument> events) {
        if (events == null || events.isEmpty()) {
            return Collections.emptyMap();
        }
        List<String> activeIds = new ArrayList<>();
        List<String> deletedIds = new ArrayList<>();
        for (EventDocument event : events) {
            if (!hasText(event.getId())) {
                continue;
            }
            if (event.getStatus() == EventStatus.DELETED || event.getDeletedAt() != null) {
                deletedIds.add(event.getId());
            } else {
                activeIds.add(event.getId());
            }
        }

        Map<String, EventMediaBreakdown> breakdowns = new HashMap<>();
        if (!activeIds.isEmpty()) {
            accumulateMediaBreakdowns(
                    breakdowns,
                    eventMediaApprovalRepository.countActiveMediaBreakdownByEventIds(activeIds, ApprovalStatus.APPROVED));
        }
        if (!deletedIds.isEmpty()) {
            accumulateMediaBreakdowns(
                    breakdowns,
                    eventMediaApprovalRepository.countDeletedWithEventMediaBreakdownByEventIds(deletedIds, ApprovalStatus.APPROVED));
        }
        return breakdowns;
    }

    private void accumulateMediaBreakdowns(
            Map<String, EventMediaBreakdown> target,
            List<EventMediaApprovalRepository.EventMediaTypeCountProjection> rows) {
        if (rows == null) {
            return;
        }
        for (var row : rows) {
            boolean isVideo = EventMediaSupport.isVideoMedia(row.mediaType(), row.mimeType(), null);
            target.merge(
                    row.eventId(),
                    EventMediaBreakdown.ZERO.add(isVideo, row.count()),
                    (existing, delta) -> new EventMediaBreakdown(
                            existing.photos() + delta.photos(),
                            existing.videos() + delta.videos()));
        }
    }

    @Override
    public EventResponse getEvent(String eventId, String userId) {
        EventDocument event = findEventEntity(eventId);

        if (EventVisibility.PRIVATE == event.getVisibility() && !isOwner(event, userId) && !isDocumentCollaborator(event, userId)) {
            throw new ForbiddenOperationException("You don't have permission to view this event");
        }

        if (EventVisibility.PROTECTED == event.getVisibility()
                && !isOwner(event, userId)
                && !isDocumentCollaborator(event, userId)
                && (!hasText(userId) || !isUserApproved(eventId, userId))) {
            return enrichEventResponse(event, AccessStatus.NO_ACCESS, true,
                    "This event is protected. You need to request access to view media.");
        }

        return enrichEventResponse(event, AccessStatus.APPROVED, null, null);
    }

    private EventResponse enrichEventResponse(EventDocument event, AccessStatus accessStatus,
                                              Boolean requiresApproval, String message) {
        EventResponse base = eventMapper.toResponse(event, accessStatus, requiresApproval, message);
        UserIntegrationService.UserProfile ownerProfile = userIntegrationService.getUserProfile(event.getOwnerUserId());
        EventMediaBreakdown bd = resolveMediaBreakdowns(List.of(event))
                .getOrDefault(event.getId(), EventMediaBreakdown.ZERO);
        return new EventResponse(
                base.eventId(), base.id(), base.ownerUserId(),
                ownerProfile.displayName(), ownerProfile.username(),
                base.title(), base.description(), base.coverImageId(), base.eventDate(),
                base.visibility(), base.moderationEnabled(), base.activityVisibility(),
                base.collaborators(), base.status(), base.createdAt(), base.deletedAt(), base.scheduledPurgeAt(),
                bd.total(), base.accessStatus(), base.requiresApproval(), base.message(),
                bd.photos(), bd.videos()
        );
    }

    @Override
    public EventResponse updateEvent(
            String eventId,
            EventUpdateRequest eventDetails,
            MultipartFile coverMedia,
            String userId) {
        EventDocument existingEvent = findEventEntity(eventId);

        if (!collaboratorService.hasPermission(eventId, userId, "canEditEventDetails")) {
            throw new ForbiddenOperationException("You don't have permission to edit this event");
        }

        validateUpdatePayload(eventDetails);

        String ownerUserId = existingEvent.getOwnerUserId();
        String oldMediaId = existingEvent.getCoverImageId();
        String newMediaId = eventCoverService.uploadCover(eventId, existingEvent.getTitle(), coverMedia, ownerUserId);

        EventDocument updatedEvent;
        try {
            updatedEvent = executeEventUpdate(eventId, eventDetails, newMediaId);
        } catch (Exception ex) {
            eventCoverService.compensateCoverUpload(newMediaId, ownerUserId, true, eventId);
            throw ex;
        }

        String actorRole = mediaSupport.resolveActorRole(updatedEvent, userId);
        String actorName = userIntegrationService.getUserDisplayName(userId);

        if (newMediaId != null && !newMediaId.equals(oldMediaId)) {
            eventCoverService.deleteOldCoverIfReplaced(eventId, ownerUserId, oldMediaId, newMediaId);
            if (coverMedia != null) {
                activityLogService.logActivity(EventActivityLogDocument.builder()
                        .eventId(eventId)
                        .eventTitle(updatedEvent.getTitle())
                        .ownerUserId(ownerUserId)
                        .actorUserId(userId)
                        .actorName(actorName)
                        .actorRole(actorRole)
                        .actionType("COVER_UPLOADED")
                        .details("Event cover replaced: " + coverMedia.getOriginalFilename())
                        .mediaId(newMediaId)
                        .fileName(coverMedia.getOriginalFilename())
                        .mediaType("IMAGE")
                        .sizeBytes(coverMedia.getSize())
                        .signedSizeDeltaBytes(coverMedia.getSize())
                        .timestamp(Instant.now())
                        .build());
            }
        }

        activityLogService.logActivity(EventActivityLogDocument.builder()
                .eventId(eventId)
                .eventTitle(updatedEvent.getTitle())
                .ownerUserId(ownerUserId)
                .actorUserId(userId)
                .actorName(actorName)
                .actorRole(actorRole)
                .actionType("EVENT_UPDATED")
                .details("Event details updated")
                .timestamp(Instant.now())
                .build());

        return enrichEventResponse(updatedEvent, AccessStatus.APPROVED, null, null);
    }

    @Override
    public EventDeleteResponse deleteEvent(String eventId, String userId) {
        purgeWindowGuard.assertNotInNightlyPurgeWindow("Deleting event");
        EventDocument event = findEventEntity(eventId);
        if (!event.getOwnerUserId().equals(userId)) {
            throw new ForbiddenOperationException("Only the event owner can delete this event");
        }

        Instant now = Instant.now();
        Instant purgeDeadline = purgeWindowGuard.currentDayPurgeDeadline();
        event.setStatus(EventStatus.DELETED);
        event.setDeletedAt(now);
        event.setScheduledPurgeAt(purgeDeadline);
        event.setDeletedByUserId(userId);
        event.setUpdatedAt(now);
        eventRepository.save(event);

        List<EventMediaApprovalDocument> activeApprovals = eventMediaApprovalRepository.findByEventIdAndDeletedAtIsNull(eventId);
        List<String> mediaIdsToSoftDelete = new ArrayList<>();
        for (EventMediaApprovalDocument approval : activeApprovals) {
            approval.setDeletedAt(now);
            approval.setDeletedWithEvent(true);
            approval.setUpdatedAt(now);
            if (hasText(approval.getMediaId())) {
                mediaIdsToSoftDelete.add(approval.getMediaId());
            }
        }
        if (!activeApprovals.isEmpty()) {
            eventMediaApprovalRepository.saveAll(activeApprovals);
        }
        if (hasText(event.getCoverImageId())) {
            mediaIdsToSoftDelete.add(event.getCoverImageId());
        }
        if (!mediaIdsToSoftDelete.isEmpty()) {
            try {
                mediaServiceClient.deleteMediaBulk(mediaIdsToSoftDelete.stream().distinct().toList(), event.getOwnerUserId());
            } catch (Exception ex) {
                log.warn("Failed bulk soft-deleting media on event {} delete: {}", eventId, ex.getMessage());
            }
        }
        return eventMapper.toDeleteResponse(eventId, "Event moved to Deleted Events until 11:55 PM IST");
    }

    @Override
    public EventResponse restoreEvent(String eventId, String userId) {
        purgeWindowGuard.assertNotInNightlyPurgeWindow("Restoring deleted event");
        EventDocument event = mediaSupport.requireEventIncludingDeleted(eventId);
        if (!event.getOwnerUserId().equals(userId)) {
            throw new ForbiddenOperationException("Only the event owner can restore this event");
        }
        if (event.getStatus() != EventStatus.DELETED && event.getDeletedAt() == null) {
            return enrichEventResponse(event, AccessStatus.APPROVED, null, null);
        }
        if (event.getScheduledPurgeAt() != null && !event.getScheduledPurgeAt().isAfter(purgeWindowGuard.now())) {
            throw new DomainValidationException("Event recovery deadline has passed (11:55 PM IST cutoff)");
        }

        String ownerId = event.getOwnerUserId();
        if (hasText(event.getCoverImageId())) {
            try {
                mediaServiceClient.restoreMedia(event.getCoverImageId(), ownerId);
            } catch (Exception ex) {
                log.warn("Cover media {} could not be restored for event {} (likely permanently purged): {}",
                        event.getCoverImageId(), eventId, ex.getMessage());
                event.setCoverImageId(null);
            }
        }

        List<EventMediaApprovalDocument> deletedApprovals = eventMediaApprovalRepository.findByEventIdAndDeletedAtIsNotNull(eventId);
        List<EventMediaApprovalDocument> restoredApprovals = new ArrayList<>();
        List<EventMediaApprovalDocument> purgedApprovals = new ArrayList<>();
        for (EventMediaApprovalDocument approval : deletedApprovals) {
            if (!Boolean.TRUE.equals(approval.getDeletedWithEvent())) {
                continue;
            }
            try {
                mediaServiceClient.restoreMedia(approval.getMediaId(), ownerId);
                approval.setDeletedAt(null);
                approval.setDeletedWithEvent(false);
                approval.setUpdatedAt(Instant.now());
                restoredApprovals.add(approval);
            } catch (Exception ex) {
                log.warn("Skipping permanently purged media {} on restore of event {}: {}",
                        approval.getMediaId(), eventId, ex.getMessage());
                purgedApprovals.add(approval);
            }
        }
        if (!restoredApprovals.isEmpty()) {
            eventMediaApprovalRepository.saveAll(restoredApprovals);
        }
        if (!purgedApprovals.isEmpty()) {
            eventMediaApprovalRepository.deleteAll(purgedApprovals);
        }

        event.setStatus(EventStatus.ACTIVE);
        event.setDeletedAt(null);
        event.setScheduledPurgeAt(null);
        event.setDeletedByUserId(null);
        event.setUpdatedAt(Instant.now());
        EventDocument restored = eventRepository.save(event);
        return enrichEventResponse(restored, AccessStatus.APPROVED, null, "Event restored with intact media");
    }

    @Override
    public EventDeleteResponse permanentlyDeleteEvent(String eventId, String userId) {
        EventDocument event = mediaSupport.requireEventIncludingDeleted(eventId);
        if (!event.getOwnerUserId().equals(userId)) {
            throw new ForbiddenOperationException("Only the event owner can permanently delete this event");
        }
        permanentlyDeleteCascade(event);
        return eventMapper.toDeleteResponse(eventId, "Event and all attached media permanently deleted");
    }

    @Override
    public EventSettingsResponse getSettings(String eventId, String userId) {
        EventDocument event = findEventEntity(eventId);
        if (!isOwner(event, userId) && !isDocumentCollaborator(event, userId)) {
            throw new ForbiddenOperationException("Only event owner or collaborators can view event settings");
        }
        return eventMapper.toSettingsResponse(event);
    }

    @Override
    public EventSettingsResponse updateSettings(
            String eventId,
            EventSettingsRequest request,
            String userId) {
        if (!collaboratorService.hasPermission(eventId, userId, "canEditEventDetails")) {
            throw new ForbiddenOperationException("You don't have permission to edit this event");
        }

        EventDocument event = findEventEntity(eventId);
        if (request.moderationEnabled() != null) {
            event.setModerationEnabled(request.moderationEnabled());
        }
        if (request.activityVisibility() != null) {
            event.setActivityVisibility(request.activityVisibility());
        }
        event.setUpdatedAt(Instant.now());
        eventRepository.save(event);
        return eventMapper.toSettingsResponse(event);
    }

    @Override
    public List<EventSummaryResponse> getEventsWithPendingRequests(String userId) {
        return getEvents(userId, EventScope.PENDING_REQUESTS, null, null, null, "newest", Pageable.unpaged()).getContent();
    }

    @Override
    public Page<EventSummaryResponse> getEventsWithPendingRequests(String userId, Pageable pageable) {
        return getEvents(userId, EventScope.PENDING_REQUESTS, null, null, null, "newest", pageable);
    }

    private EventDocument findEventEntity(String eventId) {
        return mediaSupport.requireEvent(eventId);
    }

    private EventDocument executeEventUpdate(
            String eventId,
            EventUpdateRequest eventDetails,
            String newMediaId) {
        EventDocument event = findEventEntity(eventId);

        event.setTitle(eventDetails.title().trim());
        event.setDescription(eventDetails.description() != null ? eventDetails.description().trim() : null);
        event.setEventDate(parseOptionalEventDate(eventDetails.eventDate()));
        event.setVisibility(eventDetails.visibility());
        if (eventDetails.moderationEnabled() != null) {
            event.setModerationEnabled(eventDetails.moderationEnabled());
        }
        if (eventDetails.activityVisibility() != null) {
            event.setActivityVisibility(eventDetails.activityVisibility());
        }
        if (newMediaId != null && !newMediaId.isBlank()) {
            event.setCoverImageId(newMediaId);
        }

        event.setUpdatedAt(Instant.now());
        EventDocument updatedEvent = eventRepository.save(event);
        log.info("Event database record updated successfully: {}", eventId);
        return updatedEvent;
    }

    private void permanentlyDeleteCascade(EventDocument event) {
        String eventId = event.getId();
        String ownerId = event.getOwnerUserId();
        List<EventMediaApprovalDocument> approvals = eventMediaApprovalRepository.findByEventId(eventId);
        List<String> allMediaIds = new ArrayList<>();
        for (EventMediaApprovalDocument approval : approvals) {
            if (hasText(approval.getMediaId())) {
                allMediaIds.add(approval.getMediaId());
            }
        }
        if (hasText(event.getCoverImageId())) {
            allMediaIds.add(event.getCoverImageId());
        }
        for (String mediaId : allMediaIds.stream().distinct().toList()) {
            try {
                mediaServiceClient.permanentlyDeleteMedia(mediaId, ownerId);
            } catch (Exception e) {
                log.warn("Failed permanent delete for media {} during event {} purge (recording reconciliation): {}",
                        mediaId, eventId, e.getMessage());
                orphanedMediaLogRepository.save(OrphanedMediaLogDocument.builder()
                        .eventId(eventId)
                        .oldMediaId(mediaId)
                        .userId(ownerId)
                        .permanent(true)
                        .errorMessage(e.getMessage())
                        .createdAt(Instant.now())
                        .build());
            }
        }
        eventDeletionTransactionHelper.deleteEventCascadeRecords(eventId, approvals);
    }

    private void validateCreatePayload(EventRequest request) {
        if (request.title() == null || request.title().trim().isEmpty()) {
            throw new DomainValidationException("Title is required");
        }
        request.resolvedVisibility();
    }

    private void validateUpdatePayload(EventUpdateRequest eventDetails) {
        if (eventDetails.title() == null || eventDetails.title().trim().isEmpty()) {
            throw new DomainValidationException("Title is required");
        }
        if (eventDetails.description() != null && eventDetails.description().length() > 2000) {
            throw new DomainValidationException("Description must not exceed 2000 characters");
        }
        if (eventDetails.visibility() == null) {
            throw new DomainValidationException("Visibility is required");
        }
    }

    private Instant parseOptionalEventDate(String eventDateStr) {
        if (eventDateStr == null || eventDateStr.trim().isEmpty()) {
            return null;
        }
        String trimmed = eventDateStr.trim();
        try {
            return LocalDate.parse(trimmed).atStartOfDay(ZoneId.of("UTC")).toInstant();
        } catch (Exception ignored) {
        }
        String normalized = trimmed.replace(" ", "T");
        try {
            return Instant.parse(normalized);
        } catch (Exception ignored) {
        }
        try {
            return LocalDateTime.parse(normalized).atZone(ZoneId.of("UTC")).toInstant();
        } catch (Exception ignored) {
        }
        try {
            return ZonedDateTime.parse(normalized).toInstant();
        } catch (Exception ignored) {
        }
        try {
            return OffsetDateTime.parse(normalized).toInstant();
        } catch (Exception ignored) {
        }
        throw new DomainValidationException("Invalid event date format: " + eventDateStr);
    }

    private boolean isUserApproved(String eventId, String requesterUserId) {
        return eventAccessRequestRepository.findByEventIdAndRequesterUserId(eventId, requesterUserId)
                .filter(this::isApprovedAndActive)
                .isPresent();
    }

    private boolean isApprovedAndActive(EventAccessRequestDocument request) {
        if (ApprovalStatus.APPROVED != request.getStatus()) {
            return false;
        }
        return request.getAccessExpiresAt() == null || Instant.now().isBefore(request.getAccessExpiresAt());
    }

    private boolean isOwner(EventDocument event, String userId) {
        return userId != null && userId.equals(event.getOwnerUserId());
    }

    private boolean isDocumentCollaborator(EventDocument event, String userId) {
        if (userId == null || event.getCollaborators() == null) {
            return false;
        }
        return event.getCollaborators().stream()
                .anyMatch(collaborator -> userId.equals(collaborator.getUserId()));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
