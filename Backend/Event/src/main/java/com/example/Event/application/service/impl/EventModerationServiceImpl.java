package com.example.Event.application.service.impl;

import com.example.Event.api.dto.request.BulkMediaModerationRequest;
import com.example.Event.api.dto.request.MediaModerationRequest;
import com.example.Event.api.dto.response.EventMediaModerationResponse;
import com.example.Event.application.service.helper.EventMediaSupport;
import com.example.Event.application.service.interfaces.IEmailNotificationService;
import com.example.Event.application.service.interfaces.IEventActivityLogService;
import com.example.Event.application.service.interfaces.IEventModerationService;
import com.example.Event.infrastructure.client.MediaServiceClient;
import com.example.Event.infrastructure.client.NotificationIntegrationService;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.mapper.EventMediaMapper;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.document.EventMediaApprovalDocument;
import com.example.Event.infrastructure.persistence.repository.EventMediaApprovalRepository;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.exception.DomainValidationException;
import com.example.Event.shared.exception.ForbiddenOperationException;
import com.example.Event.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/**
 * Single-responsibility moderation service handling media approval/rejection transitions,
 * notification dispatch, and approval record state.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventModerationServiceImpl implements IEventModerationService {

    private static final ApprovalStatus STATUS_PENDING = ApprovalStatus.PENDING;
    private static final ApprovalStatus STATUS_APPROVED = ApprovalStatus.APPROVED;
    private static final ApprovalStatus STATUS_REJECTED = ApprovalStatus.REJECTED;

    private final EventMediaSupport mediaSupport;
    private final EventMediaApprovalRepository approvalRepository;
    private final NotificationIntegrationService notificationIntegrationService;
    private final IEmailNotificationService emailNotificationService;
    private final UserIntegrationService userIntegrationService;
    private final MediaServiceClient mediaServiceClient;
    private final EventMediaMapper mediaMapper;
    private final IEventActivityLogService activityLogService;

    @Override
    public EventMediaModerationResponse approveMedia(String eventId, String mediaId, String userId) {
        EventDocument event = requireMediaReviewer(eventId, userId, "You don't have permission to approve media");
        ApprovalStatus status = approveMediaInternal(event, mediaId, userId);
        return mediaMapper.toModerationResponse(status, null, "Media approved successfully");
    }

    @Override
    public EventMediaModerationResponse rejectMedia(String eventId, String mediaId, String reason, String userId) {
        String effectiveReason = (reason == null || reason.isBlank()) ? "Not specified" : reason;
        EventDocument event = requireMediaReviewer(eventId, userId, "You don't have permission to reject media");
        ApprovalStatus status = rejectMediaInternal(event, mediaId, userId, effectiveReason);
        return mediaMapper.toModerationResponse(status, effectiveReason, "Media rejected");
    }

    @Override
    public EventMediaModerationResponse moderateMedia(
            String eventId,
            String mediaId,
            MediaModerationRequest request,
            String userId) {
        if (request == null || request.status() == null) {
            throw new DomainValidationException("Moderation status is required");
        }
        return switch (request.status()) {
            case APPROVED -> approveMedia(eventId, mediaId, userId);
            case REJECTED -> rejectMedia(eventId, mediaId, request.rejectionDetails(), userId);
            default -> throw new DomainValidationException("Invalid status transition requested. Allowed: APPROVED, REJECTED");
        };
    }

    @Override
    @Transactional
    public ApprovalStatus createMedia(
            String eventId,
            String mediaId,
            String uploaderUserId,
            boolean moderationEnabled,
            String fileName,
            String mimeType,
            String mediaType,
            Long sizeBytes,
            String sourceMediaId) {
        ApprovalStatus status = moderationEnabled ? STATUS_PENDING : STATUS_APPROVED;
        boolean isVideo = mediaSupport.detectIsVideo(mediaType, mimeType, fileName);
        String resolvedMediaType = isVideo ? "VIDEO" : (mediaType != null ? mediaType : "IMAGE");

        Optional<EventMediaApprovalDocument> existing = approvalRepository.findByEventIdAndMediaId(eventId, mediaId);
        if (existing.isPresent()) {
            EventMediaApprovalDocument doc = existing.get();
            boolean updated = false;
            if (doc.getDeletedAt() != null) {
                doc.setDeletedAt(null);
                doc.setStatus(status);
                doc.setUpdatedAt(Instant.now());
                updated = true;
            }
            if (doc.getFileName() == null && fileName != null) { doc.setFileName(fileName); updated = true; }
            if (doc.getMimeType() == null && mimeType != null) { doc.setMimeType(mimeType); updated = true; }
            if ((doc.getSizeBytes() == null || doc.getSizeBytes() <= 0) && sizeBytes != null && sizeBytes > 0) {
                doc.setSizeBytes(sizeBytes);
                updated = true;
            }
            if (doc.getSourceMediaId() == null && sourceMediaId != null) {
                doc.setSourceMediaId(sourceMediaId);
                updated = true;
            }
            if (isVideo && !"VIDEO".equals(doc.getMediaType())) { doc.setMediaType("VIDEO"); updated = true; }
            else if (doc.getMediaType() == null && resolvedMediaType != null) { doc.setMediaType(resolvedMediaType); updated = true; }
            if (updated) { approvalRepository.save(doc); }
            return doc.getStatus();
        }

        EventMediaApprovalDocument approval = EventMediaApprovalDocument.builder()
                .eventId(eventId)
                .mediaId(mediaId)
                .sourceMediaId(sourceMediaId)
                .uploaderUserId(uploaderUserId)
                .status(status)
                .fileName(fileName)
                .mimeType(mimeType)
                .mediaType(resolvedMediaType)
                .sizeBytes(sizeBytes)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        approvalRepository.save(approval);
        return status;
    }

    @Override
    public EventMediaModerationResponse bulkModerateMedia(String eventId, BulkMediaModerationRequest request, String userId) {
        EventDocument event = requireMediaReviewer(eventId, userId, "You don't have permission to moderate media");
        if (request.status() != STATUS_APPROVED && request.status() != STATUS_REJECTED) {
            throw new DomainValidationException("Status must be APPROVED or REJECTED");
        }
        String note = request.rejectionNote() != null && !request.rejectionNote().isBlank()
                ? request.rejectionNote().trim()
                : "Rejected during review";
        int processed = 0;
        for (String mediaId : request.mediaIds().stream().distinct().toList()) {
            if (request.status() == STATUS_APPROVED) {
                approveMediaInternal(event, mediaId, userId);
            } else {
                rejectMediaInternal(event, mediaId, userId, note);
            }
            processed++;
        }
        return mediaMapper.toModerationResponse(request.status(),
                request.status() == STATUS_REJECTED ? note : null,
                processed + " media item(s) updated");
    }

    @Override
    public ApprovalStatus getMediaStatus(String eventId, String mediaId) {
        return approvalRepository.findByEventIdAndMediaIdAndDeletedAtIsNullOrderByStatusAsc(eventId, mediaId).stream()
                .map(EventMediaApprovalDocument::getStatus)
                .findFirst()
                .orElse(ApprovalStatus.NOT_FOUND);
    }

    @Override
    public boolean isMediaApproved(String eventId, String mediaId) {
        return approvalRepository.findByEventIdAndMediaIdAndDeletedAtIsNullOrderByStatusAsc(eventId, mediaId).stream()
                .anyMatch(EventMediaApprovalDocument::isApproved);
    }

    private ApprovalStatus approveMediaInternal(EventDocument event, String mediaId, String reviewedByUserId) {
        String eventId = event.getId();
        EventMediaApprovalDocument approval = findApproval(eventId, mediaId);
        approval.setStatus(STATUS_APPROVED);
        approval.setReviewedByUserId(reviewedByUserId);
        approval.setReviewedAt(Instant.now());
        approval.setUpdatedAt(Instant.now());
        approvalRepository.save(approval);

        String mediaTitle = mediaSupport.resolveMediaTitle(mediaId);
        notifyApprovalOutcome(true, eventId, event.getTitle(), mediaTitle, approval.getUploaderUserId(), null);

        String reviewerName = resolveReviewerDisplayName(reviewedByUserId);
        activityLogService.logActivity(EventActivityLogDocument.builder()
                .eventId(eventId)
                .eventTitle(event.getTitle())
                .ownerUserId(event.getOwnerUserId())
                .actorUserId(reviewedByUserId)
                .actorName(reviewerName)
                .actorRole(mediaSupport.resolveActorRole(event, reviewedByUserId))
                .actionType("MEDIA_APPROVED")
                .details("Media approved by " + reviewerName)
                .mediaId(mediaId)
                .fileName(approval.getFileName())
                .mediaType(approval.getMediaType())
                .timestamp(Instant.now())
                .build());

        return STATUS_APPROVED;
    }

    private ApprovalStatus rejectMediaInternal(EventDocument event, String mediaId, String reviewedByUserId, String reason) {
        String eventId = event.getId();
        Instant now = Instant.now();
        EventMediaApprovalDocument approval = findApproval(eventId, mediaId);
        approval.setStatus(STATUS_REJECTED);
        approval.setReviewedByUserId(reviewedByUserId);
        approval.setReviewedAt(now);
        approval.setRejectionReason(reason);
        approval.setDeletedAt(now);
        approval.setUpdatedAt(now);
        approvalRepository.save(approval);

        String mediaTitle = mediaSupport.resolveMediaTitle(mediaId);
        notifyApprovalOutcome(false, eventId, event.getTitle(), mediaTitle, approval.getUploaderUserId(), reason);

        try {
            mediaServiceClient.deleteMedia(mediaId, event.getOwnerUserId(), reviewedByUserId);
        } catch (Exception ex) {
            log.warn("Failed to soft-delete rejected media {}: {}", mediaId, ex.getMessage());
        }

        String reviewerName = resolveReviewerDisplayName(reviewedByUserId);
        activityLogService.logActivity(EventActivityLogDocument.builder()
                .eventId(eventId)
                .eventTitle(event.getTitle())
                .ownerUserId(event.getOwnerUserId())
                .actorUserId(reviewedByUserId)
                .actorName(reviewerName)
                .actorRole(mediaSupport.resolveActorRole(event, reviewedByUserId))
                .actionType("MEDIA_REJECTED")
                .details("Media rejected by " + reviewerName + ": " + reason)
                .mediaId(mediaId)
                .fileName(approval.getFileName())
                .mediaType(approval.getMediaType())
                .timestamp(Instant.now())
                .build());

        return STATUS_REJECTED;
    }

    private void notifyApprovalOutcome(
            boolean approved,
            String eventId,
            String eventTitle,
            String mediaTitle,
            String uploaderUserId,
            String reason) {
        try {
            if (approved) {
                notificationIntegrationService.notifyMediaApproved(uploaderUserId, eventId, eventTitle, mediaTitle);
            } else {
                notificationIntegrationService.notifyMediaRejected(uploaderUserId, eventId, eventTitle, mediaTitle, reason);
            }
        } catch (Exception e) {
            log.warn("Failed to send media {} notification: {}", approved ? "approved" : "rejected", e.getMessage());
        }

        try {
            String uploaderEmail = userIntegrationService.getUserEmail(uploaderUserId);
            if (approved) {
                emailNotificationService.sendMediaApprovedEmail(uploaderEmail, eventTitle, mediaTitle);
            } else {
                emailNotificationService.sendMediaRejectedEmail(uploaderEmail, eventTitle, mediaTitle, reason);
            }
        } catch (Exception e) {
            log.warn("Failed to send media {} email: {}", approved ? "approved" : "rejected", e.getMessage());
        }
    }

    private EventMediaApprovalDocument findApproval(String eventId, String mediaId) {
        return approvalRepository.findByEventIdAndMediaIdAndDeletedAtIsNull(eventId, mediaId)
                .orElseThrow(() -> new ResourceNotFoundException("Media approval not found"));
    }

    private EventDocument requireMediaReviewer(String eventId, String userId, String message) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        if (mediaSupport.isOwner(event, userId)) {
            return event;
        }
        EventDocument.EventCollaborator collaborator = mediaSupport.getCollaboratorIfExists(event, userId);
        if (collaborator == null || !Boolean.TRUE.equals(collaborator.getCanReviewMedia())) {
            throw new ForbiddenOperationException(message);
        }
        return event;
    }

    private String resolveReviewerDisplayName(String reviewerUserId) {
        String resolved = userIntegrationService.getUserDisplayName(reviewerUserId);
        return (resolved != null && !resolved.isBlank()) ? resolved.trim() : "Event Member";
    }
}
