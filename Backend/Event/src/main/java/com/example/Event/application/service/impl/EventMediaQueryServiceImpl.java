package com.example.Event.application.service.impl;

import com.example.Event.api.dto.response.EventMediaCollectionResponse;
import com.example.Event.api.dto.response.EventMediaDetailResponse;
import com.example.Event.api.dto.response.EventMediaItemResponse;
import com.example.Event.api.dto.response.UserEventMediaListResponse;
import com.example.Event.application.service.helper.EventMediaSupport;
import com.example.Event.application.service.helper.UserProfileMediaQueryHelper;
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
import com.example.Event.shared.util.PaginationPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure read-only query service handling Event timeline, always-bounded media collections,
 * bulk uploader profile enrichment, and authorized detail lookups without read-path writes.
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
    private final UserProfileMediaQueryHelper profileMediaQueryHelper;
    private final PaginationPolicy paginationPolicy;

    @Override
    public EventMediaCollectionResponse getMediaCollection(String eventId, String userId, String view, Integer page, Integer size) {
        Pageable pageable = paginationPolicy.resolveMediaPage(page, size);
        return "timeline".equalsIgnoreCase(view) ? getTimeline(eventId, userId, pageable) : listEventMedia(eventId, userId, pageable);
    }

    @Override
    public EventMediaCollectionResponse getTimeline(String eventId, String userId) {
        return getTimeline(eventId, userId, paginationPolicy.resolveMediaPage(0, null));
    }

    @Override
    public EventMediaCollectionResponse getTimeline(String eventId, String userId, Pageable pageable) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        requireEventViewAccess(event, userId);

        Pageable bounded = paginationPolicy.clamp(pageable, paginationPolicy.resolveMediaPage(0, null).getSort());
        Page<EventMediaApprovalDocument> approvalsPage = approvalRepository
                .findByEventIdAndStatusAndDeletedAtIsNullOrderByCreatedAtDesc(eventId, ApprovalStatus.APPROVED, bounded);
        List<EventMediaItemResponse> media = approvalsPage.getContent().stream()
                .map(mediaMapper::toTimelineItem)
                .toList();
        return buildPagedCollection(eventId, media, "Timeline retrieved successfully", approvalsPage);
    }

    @Override
    public EventMediaCollectionResponse listEventMedia(String eventId, String userId) {
        return listEventMedia(eventId, userId, paginationPolicy.resolveMediaPage(0, null));
    }

    @Override
    public EventMediaCollectionResponse listEventMedia(String eventId, String userId, Pageable pageable) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        requireEventViewAccess(event, userId);

        Pageable bounded = paginationPolicy.clamp(pageable, paginationPolicy.resolveMediaPage(0, null).getSort());
        Page<EventMediaApprovalDocument> approvalsPage = approvalRepository.findByEventIdAndDeletedAtIsNull(eventId, bounded);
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

    @Override
    public UserEventMediaListResponse getUserProfileMedia(String targetUserId, String viewerUserId, Integer page, Integer size) {
        return getUserProfileMedia(targetUserId, viewerUserId, paginationPolicy.resolve(page, size, 60,
                paginationPolicy.resolveMediaPage(0, 60).getSort()));
    }

    @Override
    public UserEventMediaListResponse getUserProfileMedia(String targetUserId, String viewerUserId, Pageable pageable) {
        Pageable bounded = paginationPolicy.clamp(pageable, null);
        if (targetUserId == null || targetUserId.isBlank()) {
            return new UserEventMediaListResponse(List.of(), bounded.getPageNumber(), bounded.getPageSize(), 0L, 0, false);
        }

        boolean isOwnProfile = viewerUserId != null && !viewerUserId.isBlank() && viewerUserId.equals(targetUserId);
        if (!isOwnProfile && !userIntegrationService.isUserProfilePublic(targetUserId)) {
            return new UserEventMediaListResponse(List.of(), bounded.getPageNumber(), bounded.getPageSize(), 0L, 0, false);
        }

        return profileMediaQueryHelper.fetchProfileMediaPage(targetUserId, !isOwnProfile, bounded);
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

        List<EventMediaApprovalDocument> visible = approvals.stream()
                .filter(a -> ApprovalStatus.APPROVED == a.getStatus()
                        || isOwner
                        || isReviewer
                        || (userId != null && userId.equals(a.getUploaderUserId())))
                .toList();

        Set<String> uploaderIds = new LinkedHashSet<>();
        for (EventMediaApprovalDocument approval : visible) {
            if (approval.getUploaderUserId() != null && !approval.getUploaderUserId().isBlank()) {
                uploaderIds.add(approval.getUploaderUserId());
            }
        }
        Map<String, UserIntegrationService.UserProfile> profiles =
                uploaderIds.isEmpty() ? Map.of() : userIntegrationService.getUserProfiles(uploaderIds);

        return visible.stream()
                .map(approval -> toEventMediaItem(approval, profiles))
                .toList();
    }

    private EventMediaItemResponse toEventMediaItem(
            EventMediaApprovalDocument approval,
            Map<String, UserIntegrationService.UserProfile> profiles) {
        String uploaderUserId = approval.getUploaderUserId();
        UserIntegrationService.UserProfile profile =
                (uploaderUserId != null && !uploaderUserId.isBlank()) ? profiles.get(uploaderUserId) : null;
        String uploaderName = profile != null ? profile.displayName() : null;
        String uploaderAvatarUrl = profile != null ? profile.avatarUrl() : null;
        return mediaMapper.toDetailedItem(approval, uploaderName, uploaderAvatarUrl, null);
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
