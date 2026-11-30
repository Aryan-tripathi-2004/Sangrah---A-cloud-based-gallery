package com.example.Event.application.service.impl;

import com.example.Event.application.service.interfaces.IEventCoverService;
import com.example.Event.infrastructure.client.MediaServiceClient;
import com.example.Event.infrastructure.client.dto.MediaServiceResponse;
import com.example.Event.infrastructure.persistence.document.OrphanedMediaLogDocument;
import com.example.Event.infrastructure.persistence.repository.OrphanedMediaLogRepository;
import com.example.Event.shared.enums.MediaDomain;
import com.example.Event.shared.exception.DomainValidationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;

/**
 * Handles remote storage interactions and orphan compensation for Event cover media assets.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventCoverServiceImpl implements IEventCoverService {

    private final MediaServiceClient mediaServiceClient;
    private final OrphanedMediaLogRepository orphanedMediaLogRepository;

    @Override
    public String uploadCover(String eventId, String eventTitle, MultipartFile coverMedia, String ownerUserId) {
        if (coverMedia == null || coverMedia.isEmpty()) {
            return null;
        }
        String safeTitle = (eventTitle != null && !eventTitle.isBlank()) ? eventTitle.trim() : "Event";
        MediaServiceResponse uploadResponse = mediaServiceClient.uploadMedia(
                coverMedia,
                MediaDomain.EVENTS,
                eventId,
                safeTitle,
                ownerUserId,
                null,
                "OWNER",
                "EVENT_COVER",
                ownerUserId);
        if (uploadResponse == null || uploadResponse.resolvedMediaId() == null || uploadResponse.resolvedMediaId().isBlank()) {
            throw new DomainValidationException("Media upload did not return a cover media ID");
        }
        return uploadResponse.resolvedMediaId();
    }

    @Override
    public void compensateCoverUpload(String mediaId, String ownerUserId, boolean persistOrphanLogOnFailure, String eventId) {
        if (mediaId == null || mediaId.isBlank()) {
            return;
        }
        try {
            mediaServiceClient.deleteMedia(mediaId, ownerUserId);
        } catch (Exception cleanupError) {
            log.error("Failed to compensate/delete cover media {}: {}", mediaId, cleanupError.getMessage(), cleanupError);
            if (persistOrphanLogOnFailure) {
                recordOrphanedMedia(eventId, mediaId, ownerUserId, cleanupError.getMessage());
            }
        }
    }

    @Override
    public void deleteOldCoverIfReplaced(String eventId, String ownerUserId, String oldMediaId, String newMediaId) {
        if (oldMediaId == null || oldMediaId.isBlank() || oldMediaId.equals(newMediaId)) {
            return;
        }
        compensateCoverUpload(oldMediaId, ownerUserId, true, eventId);
    }

    private void recordOrphanedMedia(String eventId, String mediaId, String userId, String errorMessage) {
        try {
            orphanedMediaLogRepository.save(OrphanedMediaLogDocument.builder()
                    .eventId(eventId)
                    .oldMediaId(mediaId)
                    .userId(userId)
                    .errorMessage(errorMessage)
                    .createdAt(Instant.now())
                    .build());
        } catch (Exception orphanError) {
            log.error("Failed to persist orphaned cover log for {}: {}", mediaId, orphanError.getMessage(), orphanError);
        }
    }
}
