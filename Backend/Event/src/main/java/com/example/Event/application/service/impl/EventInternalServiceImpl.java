package com.example.Event.application.service.impl;

import com.example.Event.api.dto.request.EventMediaRestoreRequest;
import com.example.Event.api.dto.response.EventInternalDTO;
import com.example.Event.api.dto.response.EventInternalDetailResponse;
import com.example.Event.application.service.interfaces.IEventInternalService;
import com.example.Event.infrastructure.client.MediaServiceClient;
import com.example.Event.infrastructure.client.dto.MediaServiceResponse;
import com.example.Event.infrastructure.mapper.EventInternalMapper;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.document.EventMediaApprovalDocument;
import com.example.Event.infrastructure.persistence.repository.EventMediaApprovalRepository;
import com.example.Event.infrastructure.persistence.repository.EventRepository;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.enums.EventVisibility;
import com.example.Event.shared.exception.DomainValidationException;
import com.example.Event.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventInternalServiceImpl implements IEventInternalService {

    private final EventRepository eventRepository;
    private final EventMediaApprovalRepository approvalRepository;
    private final EventInternalMapper mapper;
    private final MediaServiceClient mediaServiceClient;

    @Override
    public EventInternalDTO getEventById(String eventId) {
        return eventRepository.findById(eventId)
                .map(mapper::toDTO)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));
    }

    @Override
    public EventInternalDetailResponse getEventInternalDetail(String eventId) {
        EventDocument event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));
        return toDetailResponse(event);
    }

    @Override
    public List<EventInternalDetailResponse> getUserEventsInternal(String userId) {
        return eventRepository.findByOwnerUserId(userId).stream()
                .map(this::toDetailResponse)
                .toList();
    }

    @Override
    public List<EventInternalDTO> getEventsByOwner(String ownerUserId) {
        return eventRepository.findByOwnerUserId(ownerUserId).stream()
                .map(mapper::toDTO)
                .toList();
    }

    @Override
    public List<EventInternalDTO> getPublicEvents() {
        return eventRepository.findByVisibility(EventVisibility.PUBLIC).stream()
                .map(mapper::toDTO)
                .toList();
    }

    @Override
    public List<EventInternalDTO> getProtectedEvents() {
        return eventRepository.findByVisibility(EventVisibility.PROTECTED).stream()
                .map(mapper::toDTO)
                .toList();
    }

    @Override
    public void restoreEventMedia(String mediaId, EventMediaRestoreRequest request) {
        log.info("♻️ [INTERNAL] Restoring event media for mediaId: {}", mediaId);
        Instant now = Instant.now();

        List<EventMediaApprovalDocument> approvals = approvalRepository.findByMediaId(mediaId);
        if (!approvals.isEmpty()) {
            List<EventMediaApprovalDocument> toRestore = new ArrayList<>();
            for (EventMediaApprovalDocument approval : approvals) {
                if (approval.getStatus() == ApprovalStatus.REJECTED) {
                    throw new DomainValidationException("Rejected event media cannot be restored from Recycle Bin");
                }
                if (approval.getEventId() != null && eventRepository.existsById(approval.getEventId())) {
                    approval.setDeletedAt(null);
                    approval.setUpdatedAt(now);
                    toRestore.add(approval);
                }
            }
            if (toRestore.isEmpty()) {
                throw new ResourceNotFoundException("Cannot restore media: parent event no longer exists");
            }
            approvalRepository.saveAll(toRestore);
            log.info("✅ [INTERNAL] Restored {} event media approval record(s) for media {}", toRestore.size(), mediaId);
            return;
        }

        // Self-healing fallback: validate ownership and reference strictly from MediaService
        MediaServiceResponse mediaDetails = null;
        try {
            mediaDetails = mediaServiceClient.getMediaDetails(mediaId);
        } catch (Exception ex) {
            log.debug("Could not fetch fallback MediaDetails for {}: {}", mediaId, ex.getMessage());
        }

        String eventId = request != null && request.eventId() != null && !request.eventId().isBlank()
                ? request.eventId()
                : (mediaDetails != null ? mediaDetails.entityRefId() : null);
        if (eventId == null || eventId.isBlank()) {
            throw new ResourceNotFoundException("Cannot restore event media: event reference not found for media " + mediaId);
        }

        EventDocument event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Cannot restore media: parent event no longer exists"));

        if (mediaDetails != null) {
            if (mediaDetails.entityRefId() != null && !mediaDetails.entityRefId().isBlank()
                    && !eventId.equals(mediaDetails.entityRefId())) {
                throw new SecurityException("Access denied: Media asset does not belong to event " + eventId);
            }
            if (mediaDetails.userId() != null && !event.getOwnerUserId().equals(mediaDetails.userId())) {
                throw new SecurityException("Access denied: Event owner mismatch for restored media");
            }
        }

        String classificationTag = request != null ? request.classificationTag() : null;
        if ((classificationTag == null || classificationTag.isBlank()) && mediaDetails != null) {
            if (mediaDetails.classificationTag() != null && !mediaDetails.classificationTag().isBlank()) {
                classificationTag = mediaDetails.classificationTag();
            } else if ("EVENT_COVER".equalsIgnoreCase(mediaDetails.domain())) {
                classificationTag = "EVENT_COVER";
            }
        }

        if ("EVENT_COVER".equalsIgnoreCase(classificationTag)) {
            if (mediaId.equals(event.getCoverImageId())) {
                return;
            }
            if (event.getCoverImageId() != null && !event.getCoverImageId().isBlank()) {
                throw new DomainValidationException("Cannot restore replaced event cover while another cover is active");
            }
            event.setCoverImageId(mediaId);
            event.setUpdatedAt(now);
            eventRepository.save(event);
            log.info("✅ [INTERNAL] Restored Event {} cover image {}", eventId, mediaId);
            return;
        }

        if (mediaId.equals(event.getCoverImageId())) {
            return;
        }

        String fileName = request != null && request.fileName() != null
                ? request.fileName()
                : (mediaDetails != null ? mediaDetails.resolvedTitle() : "restored-media");
        String mimeType = request != null && request.mimeType() != null
                ? request.mimeType()
                : (mediaDetails != null ? mediaDetails.mimeType() : null);
        boolean isVideo = (request != null && "VIDEO".equalsIgnoreCase(request.mediaType()))
                || (mimeType != null && mimeType.toLowerCase().startsWith("video/"))
                || (fileName != null && fileName.toLowerCase().matches(".*\\.(mp4|webm|mov|ogg|m4v|mkv)$"));
        String uploaderId = request != null && request.uploaderUserId() != null && !request.uploaderUserId().isBlank()
                ? request.uploaderUserId()
                : (mediaDetails != null && mediaDetails.userId() != null ? mediaDetails.userId() : event.getOwnerUserId());

        EventMediaApprovalDocument recreated = EventMediaApprovalDocument.builder()
                .eventId(eventId)
                .mediaId(mediaId)
                .uploaderUserId(uploaderId)
                .status(ApprovalStatus.APPROVED)
                .fileName(fileName)
                .mimeType(mimeType)
                .mediaType(isVideo ? "VIDEO" : "IMAGE")
                .createdAt(mediaDetails != null && mediaDetails.createdAt() != null ? mediaDetails.createdAt() : now)
                .updatedAt(now)
                .deletedAt(null)
                .build();
        approvalRepository.save(recreated);
        log.info("✅ [INTERNAL] Reconstructed and approved EventMediaApprovalDocument {} in event {}", mediaId, eventId);
    }

    private EventInternalDetailResponse toDetailResponse(EventDocument e) {
        List<String> mediaIds = approvalRepository.findByEventIdAndDeletedAtIsNull(e.getId()).stream()
                .filter(a -> a.getStatus() == ApprovalStatus.APPROVED)
                .map(EventMediaApprovalDocument::getMediaId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        return EventInternalDetailResponse.builder()
                .id(e.getId())
                .title(e.getTitle() != null ? e.getTitle() : "Untitled Event")
                .coverImageId(e.getCoverImageId())
                .visibility(e.getVisibility() != null ? e.getVisibility().name() : "PUBLIC")
                .status(e.getStatus() != null ? e.getStatus().name() : "ACTIVE")
                .mediaIds(mediaIds)
                .build();
    }
}
