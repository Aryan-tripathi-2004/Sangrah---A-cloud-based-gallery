package com.example.Event.application.service.impl;

import com.example.Event.api.dto.request.ShareFromGalleryRequest;
import com.example.Event.api.dto.response.ShareToEventResponse;
import com.example.Event.application.service.helper.EventMediaSupport;
import com.example.Event.application.service.helper.EventSharePersistenceHelper;
import com.example.Event.application.service.interfaces.IEventGalleryShareService;
import com.example.Event.application.service.upload.MediaUploadPermissionResolver;
import com.example.Event.application.service.upload.UploadContext;
import com.example.Event.infrastructure.client.MediaServiceClient;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.client.dto.MediaServiceResponse;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.document.EventMediaApprovalDocument;
import com.example.Event.infrastructure.persistence.document.OrphanedMediaLogDocument;
import com.example.Event.infrastructure.persistence.repository.EventAccessRequestRepository;
import com.example.Event.infrastructure.persistence.repository.EventMediaApprovalRepository;
import com.example.Event.infrastructure.persistence.repository.OrphanedMediaLogRepository;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.enums.EventVisibility;
import com.example.Event.shared.enums.MediaDomain;
import com.example.Event.shared.exception.ForbiddenOperationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;

/**
 * Idempotent gallery-to-event media sharing orchestrator with compensating clone cleanup
 * and durable orphaned-media outbox fallback if compensation fails.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventGalleryShareServiceImpl implements IEventGalleryShareService {

    private final EventMediaSupport mediaSupport;
    private final EventAccessRequestRepository accessRequestRepository;
    private final EventMediaApprovalRepository approvalRepository;
    private final OrphanedMediaLogRepository orphanedMediaLogRepository;
    private final MediaUploadPermissionResolver permissionResolver;
    private final UserIntegrationService userIntegrationService;
    private final MediaServiceClient mediaServiceClient;
    private final EventSharePersistenceHelper sharePersistenceHelper;

    @Override
    public ShareToEventResponse shareFromGallery(String eventId, ShareFromGalleryRequest request) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        String callerUserId = request.userId();
        boolean isOwner = mediaSupport.isOwner(event, callerUserId);
        EventDocument.EventCollaborator collab = isOwner ? null : mediaSupport.getCollaboratorIfExists(event, callerUserId);

        if (!isOwner && collab == null) {
            if (EventVisibility.PRIVATE == event.getVisibility()) {
                throw new ForbiddenOperationException("Only event owner and collaborators can add media to private events");
            }
            if (EventVisibility.PROTECTED == event.getVisibility()) {
                boolean approvedViewer = accessRequestRepository.findByEventIdAndRequesterUserId(eventId, callerUserId)
                        .filter(req -> req.getStatus() == ApprovalStatus.APPROVED
                                && (req.getAccessExpiresAt() == null || Instant.now().isBefore(req.getAccessExpiresAt())))
                        .isPresent();
                if (!approvedViewer) {
                    throw new ForbiddenOperationException("Approved access required before sharing media to this protected event");
                }
            }
        }

        ApprovalStatus targetStatus = permissionResolver.resolve(new UploadContext(event, callerUserId, collab));

        Optional<EventMediaApprovalDocument> existingShare = approvalRepository
                .findFirstByEventIdAndSourceMediaIdAndDeletedAtIsNull(eventId, request.sourceMediaId());
        if (existingShare.isPresent()) {
            EventMediaApprovalDocument existing = existingShare.get();
            log.info("[Event Share] Idempotent match for gallery source {} in event {} -> existing media {}",
                    request.sourceMediaId(), eventId, existing.getMediaId());
            return new ShareToEventResponse(
                    eventId,
                    existing.getMediaId(),
                    existing.getStatus().name(),
                    existing.getStatus() == ApprovalStatus.APPROVED
                            ? "Media already shared in event"
                            : "Media already submitted for host review");
        }

        String actorRole = mediaSupport.resolveActorRole(event, callerUserId);
        String uploaderName = userIntegrationService.getUserDisplayName(callerUserId);

        MediaServiceResponse cloned = mediaServiceClient.cloneMedia(
                request.sourceMediaId(),
                event.getOwnerUserId(),
                MediaDomain.EVENTS,
                eventId,
                event.getTitle(),
                "EVENT_MEDIA",
                callerUserId,
                uploaderName,
                actorRole);
        String clonedMediaId = cloned.resolvedMediaId();

        String detectedMediaType = mediaSupport.detectIsVideo(null, request.mimeType(), request.originalFileName())
                ? "VIDEO"
                : "IMAGE";
        boolean requireReview = targetStatus == ApprovalStatus.PENDING;

        try {
            sharePersistenceHelper.persistSharedMediaAndActivity(
                    event,
                    clonedMediaId,
                    request.sourceMediaId(),
                    callerUserId,
                    uploaderName,
                    actorRole,
                    requireReview,
                    detectedMediaType,
                    request);
        } catch (DuplicateKeyException dupEx) {
            // Concurrent request won the unique partial index (eventId, sourceMediaId); compensate our extra clone
            compensateClonedMedia(eventId, clonedMediaId, event.getOwnerUserId(), dupEx);
            EventMediaApprovalDocument winner = approvalRepository
                    .findFirstByEventIdAndSourceMediaIdAndDeletedAtIsNull(eventId, request.sourceMediaId())
                    .orElseThrow(() -> dupEx);
            log.info("[Event Share] Resolved concurrent share conflict for source {} in event {} -> winner media {}",
                    request.sourceMediaId(), eventId, winner.getMediaId());
            return new ShareToEventResponse(
                    eventId,
                    winner.getMediaId(),
                    winner.getStatus().name(),
                    winner.getStatus() == ApprovalStatus.APPROVED
                            ? "Media already shared in event"
                            : "Media already submitted for host review");
        } catch (RuntimeException persistenceFailure) {
            compensateClonedMedia(eventId, clonedMediaId, event.getOwnerUserId(), persistenceFailure);
            throw persistenceFailure;
        }

        return new ShareToEventResponse(
                eventId,
                clonedMediaId,
                targetStatus.name(),
                targetStatus == ApprovalStatus.APPROVED
                        ? "Media added to event successfully"
                        : "Media shared to event and submitted for host review");
    }

    private void compensateClonedMedia(
            String eventId,
            String clonedMediaId,
            String ownerUserId,
            RuntimeException originalFailure) {
        if (clonedMediaId == null || clonedMediaId.isBlank()) {
            return;
        }
        try {
            mediaServiceClient.permanentlyDeleteMedia(clonedMediaId, ownerUserId);
            log.info("[Event Share Compensation] Deleted orphaned clone {} after local persistence failure in event {}",
                    clonedMediaId, eventId);
        } catch (Exception compEx) {
            log.error("[Event Share Compensation] Failed deleting orphaned clone {} (recording outbox task): {}",
                    clonedMediaId, compEx.getMessage(), originalFailure);
            try {
                orphanedMediaLogRepository.save(OrphanedMediaLogDocument.builder()
                        .eventId(eventId)
                        .oldMediaId(clonedMediaId)
                        .userId(ownerUserId)
                        .permanent(true)
                        .errorMessage(compEx.getMessage())
                        .createdAt(Instant.now())
                        .build());
            } catch (Exception outboxEx) {
                log.error("[Event Share Compensation] Failed recording orphaned clone {} in outbox: {}",
                        clonedMediaId, outboxEx.getMessage());
            }
        }
    }
}
