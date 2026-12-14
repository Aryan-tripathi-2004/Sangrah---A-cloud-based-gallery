package com.example.Event.application.service.helper;

import com.example.Event.api.dto.request.ShareFromGalleryRequest;
import com.example.Event.application.service.interfaces.IEventActivityLogService;
import com.example.Event.application.service.interfaces.IEventModerationService;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.shared.enums.ApprovalStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Separate Spring bean providing a real @Transactional boundary across
 * moderation approval and activity log writes during gallery-to-event sharing.
 */
@Component
@RequiredArgsConstructor
public class EventSharePersistenceHelper {

    private final IEventModerationService moderationService;
    private final IEventActivityLogService activityLogService;

    @Transactional
    public void persistSharedMediaAndActivity(
            EventDocument event,
            String clonedMediaId,
            String sourceMediaId,
            String callerUserId,
            String uploaderName,
            String actorRole,
            boolean requireReview,
            String detectedMediaType,
            ShareFromGalleryRequest request) {
        String eventId = event.getId();
        ApprovalStatus recordedStatus = moderationService.createMedia(
                eventId,
                clonedMediaId,
                callerUserId,
                requireReview,
                request.originalFileName(),
                request.mimeType(),
                detectedMediaType,
                request.sizeBytes(),
                sourceMediaId);

        if (recordedStatus == null) {
            throw new IllegalStateException("Moderation record creation returned null status");
        }

        activityLogService.logActivity(EventActivityLogDocument.builder()
                .eventId(eventId)
                .eventTitle(event.getTitle())
                .ownerUserId(event.getOwnerUserId())
                .actorUserId(callerUserId)
                .actorName(uploaderName)
                .actorRole(actorRole)
                .actionType("MEDIA_UPLOADED")
                .details("Media shared from personal gallery: " + request.originalFileName())
                .mediaId(clonedMediaId)
                .fileName(request.originalFileName())
                .mediaType(detectedMediaType)
                .sizeBytes(request.sizeBytes())
                .signedSizeDeltaBytes(request.sizeBytes())
                .timestamp(Instant.now())
                .build());
    }
}
