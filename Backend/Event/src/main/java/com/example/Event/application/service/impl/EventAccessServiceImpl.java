package com.example.Event.application.service.impl;

import com.example.Event.api.dto.request.AccessApprovalRequest;
import com.example.Event.api.dto.request.AccessMessageRequest;
import com.example.Event.api.dto.request.AccessRejectionRequest;
import com.example.Event.api.dto.request.AccessStatusUpdateRequest;
import com.example.Event.api.dto.response.AccessApprovalResponse;
import com.example.Event.api.dto.response.AccessRejectionResponse;
import com.example.Event.api.dto.response.AccessRequestMutationResponse;
import com.example.Event.api.dto.response.AccessRequestResponse;
import com.example.Event.api.dto.response.AccessRequestsResponse;
import com.example.Event.api.dto.response.AccessRevocationResponse;
import com.example.Event.api.dto.response.AccessStatusResponse;
import com.example.Event.api.dto.response.AccessStatusUpdateResponse;
import com.example.Event.api.dto.response.EventInternalDTO;
import com.example.Event.application.service.helper.EventAccessPersistenceHelper;
import com.example.Event.application.service.interfaces.IEmailNotificationService;
import com.example.Event.application.service.interfaces.IEventAccessService;
import com.example.Event.application.service.interfaces.IEventActivityLogService;
import com.example.Event.application.service.interfaces.IEventCollaboratorService;
import com.example.Event.application.service.interfaces.IEventInternalService;
import com.example.Event.infrastructure.client.NotificationIntegrationService;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.mapper.EventAccessMapper;
import com.example.Event.infrastructure.persistence.document.EventAccessRequestDocument;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import com.example.Event.infrastructure.persistence.repository.EventAccessRequestRepository;
import com.example.Event.shared.enums.AccessStatus;
import com.example.Event.shared.enums.ApprovalDuration;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.enums.EventVisibility;
import com.example.Event.shared.exception.DomainValidationException;
import com.example.Event.shared.exception.ForbiddenOperationException;
import com.example.Event.shared.util.PaginationPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventAccessServiceImpl implements IEventAccessService {

    private static final ApprovalStatus STATUS_PENDING = ApprovalStatus.PENDING;
    private static final ApprovalStatus STATUS_APPROVED = ApprovalStatus.APPROVED;
    private static final ApprovalStatus STATUS_REJECTED = ApprovalStatus.REJECTED;
    private static final ApprovalStatus STATUS_REVOKED = ApprovalStatus.REVOKED;
    private static final int DEFAULT_ACCESS_REQUESTS_PAGE_SIZE = 50;
    private static final Sort DEFAULT_ACCESS_REQUESTS_SORT =
            Sort.by(Sort.Order.desc("requestedAt"), Sort.Order.asc("_id"));
    private static final UserIntegrationService.UserProfile FALLBACK_PROFILE =
            new UserIntegrationService.UserProfile("unknown", "User", null, null, null);

    private final EventAccessRequestRepository accessRequestRepository;
    private final EventAccessPersistenceHelper persistenceHelper;
    private final NotificationIntegrationService notificationIntegrationService;
    private final IEmailNotificationService emailNotificationService;
    private final IEventInternalService eventService;
    private final IEventCollaboratorService collaboratorService;
    private final UserIntegrationService userIntegrationService;
    private final EventAccessMapper accessMapper;
    private final IEventActivityLogService activityLogService;
    private final PaginationPolicy paginationPolicy;

    @Override
    public AccessRequestMutationResponse requestAccess(
            String eventId,
            AccessMessageRequest request,
            String userId) {
        EventInternalDTO event = eventService.getEventById(eventId);

        if (userId.equals(event.ownerUserId())) {
            throw new ForbiddenOperationException("You are the event owner. No need to request access.");
        }

        if (EventVisibility.PROTECTED != event.visibility()) {
            throw new DomainValidationException("Access requests only allowed for PROTECTED events.");
        }

        Optional<EventAccessRequestDocument> existingRequest =
                accessRequestRepository.findByEventIdAndRequesterUserId(eventId, userId);
        String normalizedMsg = request != null ? request.normalizedMessage() : null;
        if (existingRequest.isPresent()) {
            EventAccessRequestDocument existing = existingRequest.get();
            if (existing.getStatus() == STATUS_PENDING) {
                throw new DomainValidationException("You have already requested access to this event. Waiting for approval.");
            }
            if (isApprovedAndActive(existing)) {
                throw new DomainValidationException("You already have active access to this event.");
            }
            EventAccessRequestDocument reset = persistenceHelper.resetForReRequest(
                    eventId, userId, normalizedMsg,
                    "No prior access request found. Please make an initial request.");
            sendAccessRequestNotifications(event, userId);
            return accessMapper.toMutationResponse(reset, "Access request has been re-submitted to the event owner");
        }

        EventAccessRequestDocument newRequest = EventAccessRequestDocument.builder()
                .eventId(event.id())
                .requesterUserId(userId)
                .message(normalizedMsg)
                .status(STATUS_PENDING)
                .requestedAt(Instant.now())
                .build();

        EventAccessRequestDocument saved;
        try {
            saved = persistenceHelper.saveNewAccessRequest(newRequest);
        } catch (DuplicateKeyException ex) {
            throw translateDuplicateAccessRequest(eventId, userId, ex);
        }

        sendAccessRequestNotifications(event, userId);
        return accessMapper.toMutationResponse(saved, "Access request has been sent to the event owner");
    }

    @Override
    public AccessRequestsResponse listAccessRequests(String eventId, String userId) {
        return listAccessRequests(eventId, userId, null, null, null);
    }

    @Override
    public AccessRequestsResponse listAccessRequests(String eventId, String userId, Integer page, Integer size) {
        return listAccessRequests(eventId, userId, null, page, size);
    }

    @Override
    public AccessRequestsResponse listAccessRequests(
            String eventId, String userId, String status, Integer page, Integer size) {
        Pageable effective = paginationPolicy.resolve(
                page, size, DEFAULT_ACCESS_REQUESTS_PAGE_SIZE, DEFAULT_ACCESS_REQUESTS_SORT);
        return listAccessRequestsPaged(eventId, userId, resolveAllowedStatuses(status), effective);
    }

    @Override
    public AccessRequestsResponse listAccessRequests(String eventId, String userId, Pageable pageable) {
        Pageable effective = paginationPolicy.clamp(pageable, DEFAULT_ACCESS_REQUESTS_SORT);
        return listAccessRequestsPaged(eventId, userId, List.of(STATUS_PENDING, STATUS_APPROVED), effective);
    }

    private AccessRequestsResponse listAccessRequestsPaged(
            String eventId, String userId, List<ApprovalStatus> allowedStatuses, Pageable pageable) {
        EventInternalDTO event = eventService.getEventById(eventId);
        requireAccessRequestReviewer(event, userId, "Only event owner and authorized collaborators can view access requests");

        long pendingCount = accessRequestRepository.countByEventIdAndStatus(eventId, STATUS_PENDING);
        long approvedCount = accessRequestRepository.countByEventIdAndStatus(eventId, STATUS_APPROVED);

        Page<EventAccessRequestDocument> docPage = accessRequestRepository.findByEventIdAndStatusIn(
                eventId,
                allowedStatuses,
                pageable);

        List<AccessRequestResponse> requests = enrichAccessRequests(docPage.getContent());

        return accessMapper.toRequestsResponse(
                eventId,
                requests,
                docPage.getNumber(),
                docPage.getSize(),
                docPage.getTotalElements(),
                docPage.getTotalPages(),
                docPage.hasNext(),
                pendingCount,
                approvedCount);
    }

    private List<ApprovalStatus> resolveAllowedStatuses(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank() || "ALL".equalsIgnoreCase(rawStatus.trim())) {
            return List.of(STATUS_PENDING, STATUS_APPROVED);
        }
        String normalized = rawStatus.trim().toUpperCase();
        return switch (normalized) {
            case "PENDING" -> List.of(STATUS_PENDING);
            case "APPROVED" -> List.of(STATUS_APPROVED);
            default -> throw new DomainValidationException(
                    "Invalid access request status filter. Allowed: ALL, PENDING, APPROVED");
        };
    }

    @Override
    public AccessApprovalResponse approveRequest(
            String eventId,
            String requestId,
            AccessApprovalRequest request,
            String userId) {
        EventInternalDTO event = eventService.getEventById(eventId);
        requireAccessRequestReviewer(event, userId, "You don't have permission to approve access requests");

        ApprovalDuration approvalDuration = request != null ? request.resolvedApprovalDuration() : ApprovalDuration.FOREVER;
        Instant accessExpiresAt = parseAccessExpiresAt(request);

        EventAccessRequestDocument approved = persistenceHelper.approveRequest(
                eventId, requestId, userId, approvalDuration, accessExpiresAt);

        sendAccessApprovedNotifications(event, approved.getRequesterUserId());
        logGuestActivity(event, userId, approved.getRequesterUserId(), "GUEST_ADDED", "Guest access approved for: ");

        return accessMapper.toApprovalResponse(approved, approvalDuration, accessExpiresAt, "Access request approved");
    }

    @Override
    public AccessRejectionResponse rejectRequest(
            String eventId,
            String requestId,
            AccessRejectionRequest request,
            String userId) {
        EventInternalDTO event = eventService.getEventById(eventId);
        requireAccessRequestReviewer(event, userId, "You don't have permission to reject access requests");

        String reason = request != null ? request.resolvedReason() : "Request denied";
        EventAccessRequestDocument rejected = persistenceHelper.rejectRequest(eventId, requestId, userId, reason);

        sendAccessRejectedNotifications(event, rejected.getRequesterUserId(), reason);
        return accessMapper.toRejectionResponse(rejected, "Access request rejected", reason);
    }

    @Override
    public AccessRevocationResponse revokeRequest(String eventId, String requestId, String userId) {
        EventInternalDTO event = eventService.getEventById(eventId);
        requireAccessRequestReviewer(event, userId, "You don't have permission to revoke access");

        EventAccessRequestDocument revoked = persistenceHelper.revokeRequest(eventId, requestId, userId);

        sendAccessRevokedNotifications(event, revoked.getRequesterUserId());
        logGuestActivity(event, userId, revoked.getRequesterUserId(), "GUEST_REMOVED", "Guest access revoked for: ");

        return accessMapper.toRevocationResponse(STATUS_REVOKED, "Access revoked successfully");
    }

    @Override
    public AccessStatusUpdateResponse updateAccessStatus(
            String eventId,
            String requestId,
            AccessStatusUpdateRequest request,
            String userId) {
        if (request == null || request.status() == null) {
            throw new DomainValidationException("Status is required");
        }

        return switch (request.status()) {
            case APPROVED -> {
                AccessApprovalResponse r = approveRequest(
                        eventId, requestId, request.toApprovalRequest(), userId);
                yield new AccessStatusUpdateResponse(
                        r.status(), r.message(),
                        r.approvalDuration() != null ? r.approvalDuration().name() : null,
                        r.accessExpiresAt(), null);
            }
            case REJECTED -> {
                AccessRejectionResponse r = rejectRequest(
                        eventId, requestId, request.toRejectionRequest(), userId);
                yield new AccessStatusUpdateResponse(
                        r.status(), r.message(), null, null, r.reason());
            }
            case REVOKED -> {
                AccessRevocationResponse r = revokeRequest(eventId, requestId, userId);
                yield new AccessStatusUpdateResponse(
                        r.status(), r.message(), null, null, null);
            }
            default -> throw new DomainValidationException("Invalid status transition requested. Allowed: APPROVED, REJECTED, REVOKED");
        };
    }

    @Override
    public AccessRequestMutationResponse reRequestAccess(
            String eventId,
            AccessMessageRequest request,
            String userId) {
        EventInternalDTO event = eventService.getEventById(eventId);

        if (EventVisibility.PROTECTED != event.visibility()) {
            throw new DomainValidationException("Re-requests only allowed for PROTECTED events");
        }

        String normalizedMsg = request != null ? request.normalizedMessage() : null;
        EventAccessRequestDocument reRequest = persistenceHelper.resetForReRequest(
                eventId, userId, normalizedMsg,
                "No prior access request found. Please make an initial request.");

        sendAccessRequestNotifications(event, userId);
        return accessMapper.toMutationResponse(
                reRequest,
                "Your access request has been re-submitted and is awaiting owner approval");
    }

    @Override
    public AccessStatusResponse getAccessStatus(String eventId, String userId) {
        EventInternalDTO event = eventService.getEventById(eventId);

        if (userId.equals(event.ownerUserId())) {
            return accessMapper.toSimpleStatus(AccessStatus.OWNER, true, false);
        }

        if (collaboratorService.isCollaborator(eventId, userId)) {
            return accessMapper.toSimpleStatus(AccessStatus.COLLABORATOR, true, false);
        }

        Optional<EventAccessRequestDocument> request = accessRequestRepository.findByEventIdAndRequesterUserId(eventId, userId);
        if (request.isEmpty()) {
            return accessMapper.toSimpleStatus(AccessStatus.NONE, false, EventVisibility.PROTECTED == event.visibility());
        }

        EventAccessRequestDocument accessRequest = request.get();
        if (STATUS_PENDING == accessRequest.getStatus()) {
            return accessMapper.toPendingStatus(accessRequest);
        }
        if (STATUS_APPROVED == accessRequest.getStatus()) {
            return approvedStatus(accessRequest);
        }
        if (STATUS_REJECTED == accessRequest.getStatus()) {
            return accessMapper.toRejectedStatus(accessRequest);
        }
        if (STATUS_REVOKED == accessRequest.getStatus()) {
            return accessMapper.toRevokedStatus(accessRequest);
        }
        return accessMapper.toSimpleStatus(AccessStatus.UNKNOWN, false, false);
    }

    @Override
    public boolean isUserApproved(String eventId, String requesterUserId) {
        try {
            return accessRequestRepository.findByEventIdAndRequesterUserId(eventId, requesterUserId)
                    .filter(this::isApprovedAndActive)
                    .isPresent();
        } catch (Exception e) {
            log.error("Failed to check approval status: {}", e.getMessage());
            return false;
        }
    }

    private DomainValidationException translateDuplicateAccessRequest(
            String eventId, String userId, DuplicateKeyException ex) {
        Optional<EventAccessRequestDocument> winner =
                accessRequestRepository.findByEventIdAndRequesterUserId(eventId, userId);
        if (winner.isPresent()) {
            EventAccessRequestDocument doc = winner.get();
            if (doc.getStatus() == STATUS_PENDING) {
                return new DomainValidationException(
                        "You have already requested access to this event. Waiting for approval.", ex);
            }
            if (isApprovedAndActive(doc)) {
                return new DomainValidationException("You already have active access to this event.", ex);
            }
        }
        return new DomainValidationException("Your access request was updated concurrently. Please retry.", ex);
    }

    private void logGuestActivity(
            EventInternalDTO event, String actorUserId, String targetUserId, String actionType, String detailsPrefix) {
        Set<String> lookupIds = new LinkedHashSet<>();
        lookupIds.add(actorUserId);
        lookupIds.add(targetUserId);
        Map<String, UserIntegrationService.UserProfile> profiles = userIntegrationService.getUserProfiles(lookupIds);
        String actorName = profiles.getOrDefault(actorUserId, FALLBACK_PROFILE).displayName();
        String targetName = profiles.getOrDefault(targetUserId, FALLBACK_PROFILE).displayName();

        activityLogService.logActivity(EventActivityLogDocument.builder()
                .eventId(event.id())
                .eventTitle(event.title() != null ? event.title() : "Event")
                .ownerUserId(event.ownerUserId())
                .actorUserId(actorUserId)
                .actorName(actorName)
                .actorRole(actorUserId.equals(event.ownerUserId()) ? "OWNER" : "COLLABORATOR")
                .actionType(actionType)
                .details(detailsPrefix + targetName)
                .timestamp(Instant.now())
                .build());
    }

    private AccessStatusResponse approvedStatus(EventAccessRequestDocument accessRequest) {
        boolean expired = accessRequest.getAccessExpiresAt() != null
                && Instant.now().isAfter(accessRequest.getAccessExpiresAt());
        if (expired) {
            return accessMapper.toExpiredStatus(accessRequest);
        }
        return accessMapper.toApprovedStatus(accessRequest);
    }

    private boolean isApprovedAndActive(EventAccessRequestDocument request) {
        if (STATUS_APPROVED != request.getStatus()) {
            return false;
        }
        return request.getAccessExpiresAt() == null || Instant.now().isBefore(request.getAccessExpiresAt());
    }

    private void requireAccessRequestReviewer(EventInternalDTO event, String userId, String message) {
        if (userId.equals(event.ownerUserId())) {
            return;
        }
        if (!collaboratorService.hasPermission(event.id(), userId, "canReviewAccessRequests")) {
            throw new ForbiddenOperationException(message);
        }
    }

    private Instant parseAccessExpiresAt(AccessApprovalRequest request) {
        if (request == null || ApprovalDuration.UNTIL_DATE != request.resolvedApprovalDuration()
                || request.accessExpiresAt() == null || request.accessExpiresAt().isBlank()) {
            return null;
        }

        try {
            return Instant.parse(request.accessExpiresAt().trim());
        } catch (DateTimeParseException e) {
            throw new DomainValidationException("Invalid access expiration date", e);
        }
    }

    private void sendAccessRequestNotifications(EventInternalDTO event, String requesterUserId) {
        try {
            String requesterEmail = userIntegrationService.getUserEmail(requesterUserId);
            notificationIntegrationService.notifyAccessRequestReceived(
                    event.ownerUserId(),
                    event.id(),
                    event.title(),
                    requesterEmail);
        } catch (Exception e) {
            log.warn("Failed to send access request notification: {}", e.getMessage());
        }

        try {
            String ownerEmail = userIntegrationService.getUserEmail(event.ownerUserId());
            String requesterEmail = userIntegrationService.getUserEmail(requesterUserId);
            emailNotificationService.sendAccessRequestEmail(ownerEmail, event.title(), requesterEmail);
        } catch (Exception e) {
            log.warn("Failed to send access request email: {}", e.getMessage());
        }
    }

    private void sendAccessApprovedNotifications(EventInternalDTO event, String requesterUserId) {
        try {
            notificationIntegrationService.notifyAccessApproved(requesterUserId, event.id(), event.title());
        } catch (Exception e) {
            log.warn("Failed to send access approval notification: {}", e.getMessage());
        }

        try {
            String requesterEmail = userIntegrationService.getUserEmail(requesterUserId);
            emailNotificationService.sendAccessApprovedEmail(requesterEmail, event.title());
        } catch (Exception e) {
            log.warn("Failed to send access approval email: {}", e.getMessage());
        }
    }

    private void sendAccessRejectedNotifications(EventInternalDTO event, String requesterUserId, String rejectionReason) {
        try {
            notificationIntegrationService.notifyAccessRejected(requesterUserId, event.id(), event.title(), rejectionReason);
        } catch (Exception e) {
            log.warn("Failed to send access rejection notification: {}", e.getMessage());
        }

        try {
            String requesterEmail = userIntegrationService.getUserEmail(requesterUserId);
            emailNotificationService.sendAccessRejectedEmail(requesterEmail, event.title(), rejectionReason);
        } catch (Exception e) {
            log.warn("Failed to send access rejection email: {}", e.getMessage());
        }
    }

    private void sendAccessRevokedNotifications(EventInternalDTO event, String requesterUserId) {
        try {
            notificationIntegrationService.notifyAccessRevoked(requesterUserId, event.id(), event.title());
        } catch (Exception e) {
            log.warn("Failed to send access revocation notification: {}", e.getMessage());
        }

        try {
            String userEmail = userIntegrationService.getUserEmail(requesterUserId);
            emailNotificationService.sendAccessRevokedEmail(userEmail, event.title());
        } catch (Exception e) {
            log.warn("Failed to send access revocation email: {}", e.getMessage());
        }
    }

    private List<AccessRequestResponse> enrichAccessRequests(List<EventAccessRequestDocument> docs) {
        if (docs == null || docs.isEmpty()) {
            return List.of();
        }
        Set<String> requesterIds = new LinkedHashSet<>();
        for (EventAccessRequestDocument doc : docs) {
            if (doc.getRequesterUserId() != null && !doc.getRequesterUserId().isBlank()) {
                requesterIds.add(doc.getRequesterUserId());
            }
        }
        Map<String, UserIntegrationService.UserProfile> profiles =
                requesterIds.isEmpty() ? Map.of() : userIntegrationService.getUserProfiles(requesterIds);
        List<AccessRequestResponse> result = new ArrayList<>(docs.size());
        for (EventAccessRequestDocument doc : docs) {
            UserIntegrationService.UserProfile profile =
                    profiles.getOrDefault(doc.getRequesterUserId(), FALLBACK_PROFILE);
            result.add(accessMapper.toAccessRequestResponse(doc, profile.displayName(), profile.avatarUrl()));
        }
        return result;
    }
}
