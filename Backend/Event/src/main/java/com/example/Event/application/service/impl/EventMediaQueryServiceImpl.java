package com.example.Event.application.service.impl;

import com.example.Event.api.dto.response.EventMediaCollectionResponse;
import com.example.Event.api.dto.response.EventMediaDetailResponse;
import com.example.Event.api.dto.response.EventMediaItemResponse;
import com.example.Event.application.service.helper.EventMediaSupport;
import com.example.Event.application.service.interfaces.IEventAccessService;
import com.example.Event.application.service.interfaces.IEventCollaboratorService;
import com.example.Event.application.service.interfaces.IEventMediaQueryService;
import com.example.Event.application.service.interfaces.IEventModerationService;
import com.example.Event.infrastructure.client.MediaServiceClient;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.client.dto.MediaServiceResponse;
import com.example.Event.infrastructure.mapper.EventMediaMapper;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.document.EventMediaApprovalDocument;
import com.example.Event.infrastructure.persistence.repository.EventMediaApprovalRepository;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.enums.EventVisibility;
import com.example.Event.shared.exception.ForbiddenOperationException;
import com.example.Event.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Handles Event media queries, strict visibility/moderation BOLA enforcement,
 * uploader profile enrichment, and timeline/gallery pagination.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventMediaQueryServiceImpl implements IEventMediaQueryService {

    private final EventMediaSupport mediaSupport;
    private final EventMediaApprovalRepository approvalRepository;
    private final IEventCollaboratorService collaboratorService;
    private final IEventAccessService accessService;
    private final IEventModerationService moderationService;
    private final MediaServiceClient mediaServiceClient;
    private final UserIntegrationService userIntegrationService;
    private final EventMediaMapper mediaMapper;

    @Override
    public EventMediaCollectionResponse getMediaCollection(String eventId, String userId, String view, Integer page, Integer size) {
        if (page != null || size != null) {
            int p = page != null ? Math.max(0, page) : 0;
            int s = size != null ? Math.min(100, Math.max(1, size)) : 50;
            Pageable pageable = PageRequest.of(p, s);
            return "timeline".equalsIgnoreCase(view) ? getTimeline(eventId, userId, pageable) : listEventMedia(eventId, userId, pageable);
        }
        return "timeline".equalsIgnoreCase(view) ? getTimeline(eventId, userId) : listEventMedia(eventId, userId);
    }

    @Override
    public EventMediaCollectionResponse getTimeline(String eventId, String userId) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        requireEventViewAccess(event, userId);

        List<EventMediaItemResponse> media = approvalRepository
                .findByEventIdAndStatusAndDeletedAtIsNullOrderByCreatedAtDesc(eventId, ApprovalStatus.APPROVED)
                .stream()
                .map(this::toTimelineItem)
                .toList();
        return mediaMapper.toCollectionResponse(eventId, media, "Timeline retrieved successfully");
    }

    @Override
    public EventMediaCollectionResponse getTimeline(String eventId, String userId, Pageable pageable) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        requireEventViewAccess(event, userId);

        Page<EventMediaApprovalDocument> approvalsPage = approvalRepository
                .findByEventIdAndStatusAndDeletedAtIsNullOrderByCreatedAtDesc(eventId, ApprovalStatus.APPROVED, pageable);
        List<EventMediaItemResponse> media = approvalsPage.getContent().stream().map(this::toTimelineItem).toList();
        return buildPagedCollection(eventId, media, "Timeline retrieved successfully", approvalsPage);
    }

    @Override
    public EventMediaCollectionResponse listEventMedia(String eventId, String userId) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        requireEventViewAccess(event, userId);

        List<EventMediaApprovalDocument> approvals = approvalRepository.findByEventIdAndDeletedAtIsNull(eventId);
        List<EventMediaItemResponse> media = filterAndEnrichMedia(event, userId, approvals);

        return mediaMapper.toCollectionResponse(
                eventId, media, "Event media loaded", 0, media.size(), media.size(), 1, false,
                countStatus(eventId, ApprovalStatus.PENDING),
                countStatus(eventId, ApprovalStatus.APPROVED),
                countStatus(eventId, ApprovalStatus.REJECTED));
    }

    @Override
    public EventMediaCollectionResponse listEventMedia(String eventId, String userId, Pageable pageable) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        requireEventViewAccess(event, userId);

        Page<EventMediaApprovalDocument> approvalsPage = approvalRepository.findByEventIdAndDeletedAtIsNull(eventId, pageable);
        List<EventMediaItemResponse> media = filterAndEnrichMedia(event, userId, approvalsPage.getContent());
        return buildPagedCollection(eventId, media, "Event media loaded", approvalsPage);
    }

    @Override
    public EventMediaDetailResponse getAuthorizedMediaDetails(String eventId, String mediaId, String userId) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        requireEventViewAccess(event, userId);

        List<EventMediaApprovalDocument> approvals =
                approvalRepository.findByEventIdAndMediaIdAndDeletedAtIsNullOrderByStatusAsc(eventId, mediaId);
        if (approvals.isEmpty()) {
            throw new ResourceNotFoundException("Media not found in event");
        }
        EventMediaApprovalDocument approval = approvals.stream()
                .filter(c -> ApprovalStatus.APPROVED == c.getStatus())
                .findFirst()
                .orElse(approvals.get(0));

        if (ApprovalStatus.APPROVED != approval.getStatus()) {
            boolean isEventOwner = mediaSupport.isOwner(event, userId);
            boolean isUploader = userId != null && userId.equals(approval.getUploaderUserId());
            boolean isReviewer = userId != null && collaboratorService.hasPermission(eventId, userId, "canReviewMedia");
            if (!isEventOwner && !isUploader && !isReviewer) {
                throw new ForbiddenOperationException("Media is pending approval and you don't have permission to view it");
            }
        }

        MediaServiceResponse mediaDetails = mediaServiceClient.getMediaDetails(mediaId);
        ApprovalStatus moderationStatus = moderationService.getMediaStatus(eventId, mediaId);
        return mediaMapper.toDetailResponse(mediaId, eventId, mediaDetails, moderationStatus);
    }

    private void requireEventViewAccess(EventDocument event, String userId) {
        if (EventVisibility.PRIVATE == event.getVisibility()
                && !mediaSupport.isOwner(event, userId)
                && !mediaSupport.isDocumentCollaborator(event, userId)) {
            throw new ForbiddenOperationException("You don't have permission to view this private event");
        }
        if (EventVisibility.PROTECTED == event.getVisibility()
                && !mediaSupport.isOwner(event, userId)
                && !mediaSupport.isDocumentCollaborator(event, userId)
                && (userId == null || !accessService.isUserApproved(event.getId(), userId))) {
            throw new ForbiddenOperationException("You don't have permission to access this protected event");
        }
    }

    private List<EventMediaItemResponse> filterAndEnrichMedia(
            EventDocument event,
            String userId,
            List<EventMediaApprovalDocument> approvals) {
        boolean isOwner = mediaSupport.isOwner(event, userId);
        boolean isReviewer = userId != null && collaboratorService.hasPermission(event.getId(), userId, "canReviewMedia");
        Map<String, UserIntegrationService.UserProfile> profileCache = new HashMap<>();

        return approvals.stream()
                .filter(a -> ApprovalStatus.APPROVED == a.getStatus()
                        || isOwner
                        || isReviewer
                        || (userId != null && userId.equals(a.getUploaderUserId())))
                .map(approval -> toEventMediaItem(approval, profileCache))
                .toList();
    }

    private EventMediaItemResponse toTimelineItem(EventMediaApprovalDocument approval) {
        enrichApprovalMetadataIfNeeded(approval);
        return mediaMapper.toTimelineItem(approval);
    }

    private EventMediaItemResponse toEventMediaItem(
            EventMediaApprovalDocument approval,
            Map<String, UserIntegrationService.UserProfile> profileCache) {
        enrichApprovalMetadataIfNeeded(approval);
        String uploaderUserId = approval.getUploaderUserId();
        String uploaderName = null;
        String uploaderAvatarUrl = null;
        if (uploaderUserId != null && !uploaderUserId.isBlank()) {
            UserIntegrationService.UserProfile profile =
                    profileCache.computeIfAbsent(uploaderUserId, userIntegrationService::getUserProfile);
            uploaderName = profile.displayName();
            uploaderAvatarUrl = profile.avatarUrl();
        }
        return mediaMapper.toDetailedItem(approval, uploaderName, uploaderAvatarUrl, null);
    }

    private void enrichApprovalMetadataIfNeeded(EventMediaApprovalDocument approval) {
        boolean needsMime = approval.getMimeType() == null || approval.getMimeType().isBlank();
        boolean needsName = approval.getFileName() == null || approval.getFileName().isBlank();
        boolean needsType = approval.getMediaType() == null || "IMAGE".equalsIgnoreCase(approval.getMediaType());
        if (!needsMime && !needsName && !needsType) {
            return;
        }
        try {
            MediaServiceResponse details = mediaServiceClient.getMediaDetails(approval.getMediaId());
            if (details == null) {
                return;
            }
            boolean changed = false;
            if (needsName && details.resolvedTitle() != null) {
                approval.setFileName(details.resolvedTitle());
                changed = true;
            }
            if (needsMime && details.mimeType() != null) {
                approval.setMimeType(details.mimeType());
                changed = true;
            }
            String effectiveMime = approval.getMimeType() != null ? approval.getMimeType() : details.mimeType();
            String effectiveName = approval.getFileName() != null ? approval.getFileName() : details.resolvedTitle();
            String correctType = mediaSupport.detectIsVideo(details.mediaType(), effectiveMime, effectiveName) ? "VIDEO" : "IMAGE";
            if (!correctType.equals(approval.getMediaType())) {
                approval.setMediaType(correctType);
                changed = true;
            }
            if (changed) {
                approvalRepository.save(approval);
            }
        } catch (Exception e) {
            log.warn("Could not enrich media approval metadata for {}: {}", approval.getMediaId(), e.getMessage());
        }
    }

    private EventMediaCollectionResponse buildPagedCollection(
            String eventId, List<EventMediaItemResponse> media, String message, Page<EventMediaApprovalDocument> page) {
        return mediaMapper.toCollectionResponse(
                eventId, media, message, page.getNumber(), page.getSize(), page.getTotalElements(),
                page.getTotalPages(), page.hasNext(),
                countStatus(eventId, ApprovalStatus.PENDING),
                countStatus(eventId, ApprovalStatus.APPROVED),
                countStatus(eventId, ApprovalStatus.REJECTED));
    }

    private long countStatus(String eventId, ApprovalStatus status) {
        return approvalRepository.countByEventIdAndStatusAndDeletedAtIsNull(eventId, status);
    }
}
