package com.example.Event.application.service.impl;

import com.example.Event.api.dto.request.AddCollaboratorRequest;
import com.example.Event.api.dto.request.CollaboratorPermissionsRequest;
import com.example.Event.api.dto.response.CollaboratorMutationResponse;
import com.example.Event.api.dto.response.EventParticipantsResponse;
import com.example.Event.api.dto.response.ParticipantResponse;
import com.example.Event.application.service.helper.EventMediaSupport;
import com.example.Event.application.service.helper.EventParticipantPersistenceHelper;
import com.example.Event.application.service.interfaces.IEventActivityLogService;
import com.example.Event.application.service.interfaces.IEventCollaboratorService;
import com.example.Event.application.service.interfaces.IEventParticipantService;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.persistence.document.EventAccessRequestDocument;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.exception.DomainValidationException;
import com.example.Event.shared.exception.ForbiddenOperationException;
import com.example.Event.shared.exception.ResourceNotFoundException;
import com.example.Event.shared.util.PaginationPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventParticipantServiceImpl implements IEventParticipantService {

    private static final int DEFAULT_PARTICIPANT_PAGE_SIZE = 50;
    private static final Sort DEFAULT_GUEST_SORT =
            Sort.by(Sort.Order.desc("requestedAt"), Sort.Order.asc("_id"));
    private static final UserIntegrationService.UserProfile FALLBACK_PROFILE =
            new UserIntegrationService.UserProfile("unknown", "User", null, null, null);

    private final MongoTemplate mongoTemplate;
    private final EventMediaSupport mediaSupport;
    private final EventParticipantPersistenceHelper persistenceHelper;
    private final IEventCollaboratorService collaboratorService;
    private final IEventActivityLogService activityLogService;
    private final UserIntegrationService userIntegrationService;
    private final PaginationPolicy paginationPolicy;

    @Override
    public EventParticipantsResponse listParticipants(String eventId, String requesterUserId) {
        return listParticipants(eventId, requesterUserId, (Integer) null, (Integer) null);
    }

    @Override
    public EventParticipantsResponse listParticipants(
            String eventId, String requesterUserId, Integer page, Integer size) {
        Pageable effective = paginationPolicy.resolve(page, size, DEFAULT_PARTICIPANT_PAGE_SIZE, DEFAULT_GUEST_SORT);
        return listParticipantsPaged(eventId, requesterUserId, effective);
    }

    @Override
    public EventParticipantsResponse listParticipants(String eventId, String requesterUserId, Pageable pageable) {
        Pageable effective = paginationPolicy.clamp(pageable, DEFAULT_GUEST_SORT);
        return listParticipantsPaged(eventId, requesterUserId, effective);
    }

    private EventParticipantsResponse listParticipantsPaged(
            String eventId, String requesterUserId, Pageable pageable) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        boolean isOwnerOrCollab = (requesterUserId != null && requesterUserId.equals(event.getOwnerUserId()))
                || mediaSupport.isDocumentCollaborator(event, requesterUserId);
        if (!isOwnerOrCollab) {
            throw new ForbiddenOperationException("Only the event owner or collaborators can view participants");
        }

        List<ParticipantEntry> staticEntries = new ArrayList<>();
        Set<String> seenStaticIds = new HashSet<>();

        if (event.getOwnerUserId() != null && !event.getOwnerUserId().isBlank()) {
            seenStaticIds.add(event.getOwnerUserId());
            staticEntries.add(new ParticipantEntry(event.getOwnerUserId(), "OWNER", null));
        }

        if (event.getCollaborators() != null) {
            for (EventDocument.EventCollaborator collab : event.getCollaborators()) {
                if (collab.getUserId() != null && !collab.getUserId().isBlank() && seenStaticIds.add(collab.getUserId())) {
                    staticEntries.add(new ParticipantEntry(collab.getUserId(), "COLLABORATOR", extractPermissions(collab)));
                }
            }
        }

        Criteria guestCriteria = buildActiveGuestCriteria(eventId, seenStaticIds, Instant.now());
        long guestTotal = mongoTemplate.count(Query.query(guestCriteria), EventAccessRequestDocument.class);
        long totalElements = staticEntries.size() + guestTotal;

        int validPage = pageable.getPageNumber();
        int validSize = pageable.getPageSize();
        long offset = (long) validPage * validSize;

        List<ParticipantEntry> pageEntries = new ArrayList<>(Math.min(validSize, (int) Math.max(0L, totalElements - offset)));
        if (offset < staticEntries.size()) {
            int start = (int) offset;
            int end = Math.min(staticEntries.size(), start + validSize);
            pageEntries.addAll(staticEntries.subList(start, end));
        }

        int remainingSlots = validSize - pageEntries.size();
        if (remainingSlots > 0 && guestTotal > 0L) {
            long guestSkip = Math.max(0L, offset - staticEntries.size());
            if (guestSkip < guestTotal) {
                Query guestPageQuery = Query.query(guestCriteria)
                        .with(DEFAULT_GUEST_SORT)
                        .skip(guestSkip)
                        .limit(remainingSlots);
                List<EventAccessRequestDocument> guestDocs =
                        mongoTemplate.find(guestPageQuery, EventAccessRequestDocument.class);
                for (EventAccessRequestDocument doc : guestDocs) {
                    pageEntries.add(new ParticipantEntry(doc.getRequesterUserId(), "GUEST", null));
                }
            }
        }

        List<ParticipantResponse> participants = resolvePageProfiles(pageEntries);
        int totalPages = Math.max(1, (int) Math.ceil((double) totalElements / validSize));
        boolean hasMore = !participants.isEmpty() && offset + participants.size() < totalElements;
        return new EventParticipantsResponse(eventId, participants, validPage, validSize, totalElements, totalPages, hasMore);
    }

    @Override
    public CollaboratorMutationResponse promoteGuestToCollaborator(
            String eventId,
            String participantUserId,
            CollaboratorPermissionsRequest permissions,
            String requesterUserId) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        if (!requesterUserId.equals(event.getOwnerUserId())) {
            throw new ForbiddenOperationException("Only the event owner can promote a guest to collaborator");
        }
        if (participantUserId.equals(event.getOwnerUserId())) {
            throw new DomainValidationException("Event owner cannot be promoted to collaborator");
        }
        UserIntegrationService.UserProfile profile = userIntegrationService.getUserProfile(participantUserId);
        if (profile.email() == null || profile.email().isBlank()) {
            throw new ResourceNotFoundException("Unable to resolve participant email for promotion");
        }
        CollaboratorPermissionsRequest effectivePerms = permissions != null
                ? permissions
                : new CollaboratorPermissionsRequest(true, false, false, false, false, false);

        return collaboratorService.addCollaborator(
                eventId,
                new AddCollaboratorRequest(
                        profile.email(),
                        effectivePerms,
                        effectivePerms.uploadMediaOrFalse(),
                        effectivePerms.reviewMediaOrFalse(),
                        effectivePerms.reviewAccessRequestsOrFalse(),
                        effectivePerms.directUploadOrFalse(),
                        effectivePerms.deleteMediaOrFalse(),
                        effectivePerms.editEventDetailsOrFalse()),
                requesterUserId);
    }

    @Override
    public void removeParticipant(String eventId, String participantUserId, String requesterUserId) {
        log.info("Removing participant {} from event {} by requester: {}", participantUserId, eventId, requesterUserId);

        EventParticipantPersistenceHelper.RemovedParticipantContext context =
                persistenceHelper.revokeAccessAndRemoveCollaborator(eventId, participantUserId, requesterUserId);

        Set<String> lookupIds = new LinkedHashSet<>();
        lookupIds.add(requesterUserId);
        lookupIds.add(participantUserId);
        Map<String, UserIntegrationService.UserProfile> profiles = userIntegrationService.getUserProfiles(lookupIds);
        String actorName = profiles.getOrDefault(requesterUserId, FALLBACK_PROFILE).displayName();
        String targetName = profiles.getOrDefault(participantUserId, FALLBACK_PROFILE).displayName();

        activityLogService.logActivity(EventActivityLogDocument.builder()
                .eventId(eventId)
                .eventTitle(context.eventTitle())
                .ownerUserId(context.ownerUserId())
                .actorUserId(requesterUserId)
                .actorName(actorName)
                .actorRole("OWNER")
                .actionType("GUEST_REMOVED")
                .details("Participant removed: " + targetName)
                .timestamp(Instant.now())
                .build());
    }

    private Criteria buildActiveGuestCriteria(String eventId, Set<String> excludedUserIds, Instant now) {
        List<Criteria> andClauses = new ArrayList<>();
        andClauses.add(Criteria.where("requesterUserId").ne(null));
        andClauses.add(Criteria.where("requesterUserId").ne(""));
        if (!excludedUserIds.isEmpty()) {
            andClauses.add(Criteria.where("requesterUserId").nin(excludedUserIds));
        }
        andClauses.add(new Criteria().orOperator(
                Criteria.where("accessExpiresAt").is(null),
                Criteria.where("accessExpiresAt").gt(now)
        ));
        return Criteria.where("eventId").is(eventId)
                .and("status").is(ApprovalStatus.APPROVED)
                .andOperator(andClauses.toArray(Criteria[]::new));
    }

    private List<ParticipantResponse> resolvePageProfiles(List<ParticipantEntry> entries) {
        if (entries.isEmpty()) {
            return List.of();
        }
        Set<String> userIds = new LinkedHashSet<>();
        for (ParticipantEntry entry : entries) {
            userIds.add(entry.userId());
        }
        Map<String, UserIntegrationService.UserProfile> profiles = userIntegrationService.getUserProfiles(userIds);
        List<ParticipantResponse> responses = new ArrayList<>(entries.size());
        for (ParticipantEntry entry : entries) {
            UserIntegrationService.UserProfile profile = profiles.getOrDefault(entry.userId(), FALLBACK_PROFILE);
            responses.add(new ParticipantResponse(
                    entry.userId(),
                    profile.email(),
                    profile.displayName(),
                    profile.username(),
                    profile.avatarUrl(),
                    entry.role(),
                    entry.permissions()
            ));
        }
        return responses;
    }

    private List<String> extractPermissions(EventDocument.EventCollaborator collab) {
        List<String> perms = new ArrayList<>();
        if (Boolean.TRUE.equals(collab.getCanUploadMedia())) perms.add("canUploadMedia");
        if (Boolean.TRUE.equals(collab.getCanDirectUpload())) perms.add("canDirectUpload");
        if (Boolean.TRUE.equals(collab.getCanReviewMedia())) perms.add("canReviewMedia");
        if (Boolean.TRUE.equals(collab.getCanReviewAccessRequests())) perms.add("canReviewAccessRequests");
        if (Boolean.TRUE.equals(collab.getCanDeleteMedia())) perms.add("canDeleteMedia");
        if (Boolean.TRUE.equals(collab.getCanEditEventDetails())) perms.add("canEditEventDetails");
        return perms;
    }

    private record ParticipantEntry(String userId, String role, List<String> permissions) {}
}
