package com.example.Event.application.service.impl;

import com.example.Event.api.dto.response.EventMediaCollectionResponse;
import com.example.Event.api.dto.response.EventMediaDetailResponse;
import com.example.Event.api.dto.response.EventMediaFileResponse;
import com.example.Event.api.dto.response.EventMediaUploadResponse;
import com.example.Event.api.dto.response.MessageResponse;
import com.example.Event.application.service.helper.EventMediaSupport;
import com.example.Event.application.service.interfaces.IEventAccessService;
import com.example.Event.application.service.interfaces.IEventActivityLogService;
import com.example.Event.application.service.interfaces.IEventCollaboratorService;
import com.example.Event.application.service.interfaces.IEventMediaLifecycleService;
import com.example.Event.application.service.interfaces.IEventMediaQueryService;
import com.example.Event.application.service.interfaces.IEventModerationService;
import com.example.Event.infrastructure.client.MediaServiceClient;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.client.dto.MediaServiceResponse;
import com.example.Event.infrastructure.mapper.EventMediaMapper;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.document.EventMediaApprovalDocument;
import com.example.Event.infrastructure.persistence.document.OrphanedMediaLogDocument;
import com.example.Event.infrastructure.persistence.repository.EventMediaApprovalRepository;
import com.example.Event.infrastructure.persistence.repository.OrphanedMediaLogRepository;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.enums.EventVisibility;
import com.example.Event.shared.enums.MediaDomain;
import com.example.Event.shared.exception.DomainValidationException;
import com.example.Event.shared.exception.ForbiddenOperationException;
import com.example.Event.shared.exception.ResourceNotFoundException;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Coordinates Event media writes, streaming with HTTP 206 byte ranges, and soft-deletion,
 * delegating collection queries and metadata enrichment to {@link IEventMediaQueryService}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventMediaLifecycleServiceImpl implements IEventMediaLifecycleService {

    private static final long MAX_CHUNK_BYTES = 2L * 1024L * 1024L;

    private final EventMediaSupport mediaSupport;
    private final EventMediaApprovalRepository approvalRepository;
    private final OrphanedMediaLogRepository orphanedMediaLogRepository;
    private final IEventCollaboratorService collaboratorService;
    private final IEventAccessService accessService;
    private final IEventModerationService moderationService;
    private final IEventMediaQueryService mediaQueryService;
    private final MediaServiceClient mediaServiceClient;
    private final UserIntegrationService userIntegrationService;
    private final EventMediaMapper mediaMapper;
    private final IEventActivityLogService activityLogService;

    @Override
    public EventMediaFileResponse getMediaFile(String eventId, String mediaId, String userId) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        requireMediaReadAccess(event, userId);

        List<EventMediaApprovalDocument> approvals =
                approvalRepository.findByEventIdAndMediaIdAndDeletedAtIsNullOrderByStatusAsc(eventId, mediaId);
        if (approvals.isEmpty()) {
            throw new ResourceNotFoundException("Media not found in event");
        }

        EventMediaApprovalDocument approval = approvals.stream()
                .filter(candidate -> ApprovalStatus.APPROVED == candidate.getStatus())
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

        byte[] fileBytes;
        try {
            fileBytes = mediaServiceClient.getMediaFile(mediaId, event.getOwnerUserId());
        } catch (FeignException.NotFound ex) {
            log.warn("Media {} not found or permanently deleted in MediaService: {}", mediaId, ex.getMessage());
            approvalRepository.delete(approval);
            throw new ResourceNotFoundException("Media not found or permanently deleted: " + mediaId);
        }
        return mediaMapper.toFileResponse(fileBytes, resolveContentType(mediaId, approval.getFileName()));
    }

    @Override
    public ResponseEntity<?> getMediaResponse(String eventId, String mediaId, String acceptHeader, String rangeHeader, String userId) {
        if (acceptHeader != null && acceptHeader.contains(MediaType.APPLICATION_JSON_VALUE)
                && !acceptHeader.contains("image/") && !acceptHeader.contains("video/") && !acceptHeader.contains("*/*")) {
            return ResponseEntity.ok(mediaQueryService.getAuthorizedMediaDetails(eventId, mediaId, userId));
        }

        EventMediaFileResponse fileResponse = getMediaFile(eventId, mediaId, userId);
        Resource resource = fileResponse.content();
        ContentDisposition disposition = ContentDisposition.inline()
                .filename("event_media_" + mediaId, StandardCharsets.UTF_8)
                .build();

        long contentLength = resolveContentLength(resource);
        if (rangeHeader != null && !rangeHeader.isBlank() && contentLength > 0) {
            try {
                List<HttpRange> ranges = HttpRange.parseRanges(rangeHeader);
                if (!ranges.isEmpty()) {
                    HttpRange range = ranges.get(0);
                    long start = range.getRangeStart(contentLength);
                    long end = range.getRangeEnd(contentLength);
                    if (start >= contentLength || start > end) {
                        return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                                .header(HttpHeaders.CONTENT_RANGE, "bytes */" + contentLength)
                                .build();
                    }
                    long length = Math.min(MAX_CHUNK_BYTES, end - start + 1);
                    return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                            .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                            .header("X-Content-Type-Options", "nosniff")
                            .contentType(fileResponse.contentType())
                            .body(new ResourceRegion(resource, start, length));
                }
            } catch (IllegalArgumentException ex) {
                return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                        .header(HttpHeaders.CONTENT_RANGE, "bytes */" + contentLength)
                        .build();
            }
        }

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header("X-Content-Type-Options", "nosniff")
                .contentType(fileResponse.contentType())
                .body(resource);
    }

    @Override
    public EventMediaUploadResponse uploadMedia(String eventId, MultipartFile file, String userId, String userEmail) {
        if (file == null || file.isEmpty()) {
            throw new DomainValidationException("File is empty");
        }

        EventDocument event = mediaSupport.requireEvent(eventId);
        ApprovalStatus approvalStatus = determineModerationStatus(event, userId, userEmail);

        String storageOwnerUserId = event.getOwnerUserId();
        String uploaderRole = mediaSupport.isOwner(event, userId)
                ? "OWNER"
                : (mediaSupport.isDocumentCollaborator(event, userId) ? "COLLABORATOR" : "GUEST");
        MediaServiceResponse mediaResponse = mediaServiceClient.uploadMedia(
                file, MediaDomain.EVENTS, eventId, event.getTitle(), userId, userEmail, uploaderRole, storageOwnerUserId);
        String mediaId = extractMediaId(mediaResponse);
        boolean isPending = ApprovalStatus.PENDING == approvalStatus;

        try {
            String originalFilename = file.getOriginalFilename();
            String contentType = file.getContentType();
            String detectedMediaType = mediaSupport.detectIsVideo(null, contentType, originalFilename) ? "VIDEO" : "IMAGE";
            moderationService.createMedia(eventId, mediaId, userId, isPending, originalFilename, contentType, detectedMediaType);

            activityLogService.logActivity(EventActivityLogDocument.builder()
                    .eventId(eventId)
                    .eventTitle(event.getTitle())
                    .ownerUserId(event.getOwnerUserId())
                    .actorUserId(userId)
                    .actorName(userIntegrationService.getUserDisplayName(userId))
                    .actorRole(uploaderRole)
                    .actionType("MEDIA_UPLOADED")
                    .details("Media uploaded: " + originalFilename)
                    .mediaId(mediaId)
                    .fileName(originalFilename)
                    .mediaType(detectedMediaType)
                    .sizeBytes(file.getSize())
                    .signedSizeDeltaBytes(file.getSize())
                    .timestamp(Instant.now())
                    .build());
        } catch (Exception ex) {
            compensateOrphanedUpload(eventId, mediaId, userId, storageOwnerUserId, ex);
            throw ex;
        }

        String message = switch (approvalStatus) {
            case APPROVED -> "Media uploaded successfully and auto-approved";
            case PENDING -> "Media uploaded successfully, awaiting approval";
            default -> "Media upload failed - check permissions";
        };
        return mediaMapper.toUploadResponse(mediaId, approvalStatus, message);
    }

    @Override
    public EventMediaCollectionResponse getTimeline(String eventId, String userId) {
        return mediaQueryService.getTimeline(eventId, userId);
    }

    @Override
    public EventMediaCollectionResponse getTimeline(String eventId, String userId, Pageable pageable) {
        return mediaQueryService.getTimeline(eventId, userId, pageable);
    }

    @Override
    public EventMediaCollectionResponse listEventMedia(String eventId, String userId) {
        return mediaQueryService.listEventMedia(eventId, userId);
    }

    @Override
    public EventMediaCollectionResponse listEventMedia(String eventId, String userId, Pageable pageable) {
        return mediaQueryService.listEventMedia(eventId, userId, pageable);
    }

    @Override
    public EventMediaCollectionResponse getMediaCollection(String eventId, String userId, String view, Integer page, Integer size) {
        return mediaQueryService.getMediaCollection(eventId, userId, view, page, size);
    }

    @Override
    public EventMediaDetailResponse getMedia(String eventId, String mediaId, String userId) {
        return mediaQueryService.getAuthorizedMediaDetails(eventId, mediaId, userId);
    }

    @Override
    public MessageResponse deleteMedia(String eventId, String mediaId, String userId) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        List<EventMediaApprovalDocument> approvals =
                approvalRepository.findByEventIdAndMediaIdAndDeletedAtIsNullOrderByStatusAsc(eventId, mediaId);
        if (approvals.isEmpty()) {
            throw new ResourceNotFoundException("Media not found in event: " + mediaId);
        }
        EventMediaApprovalDocument approval = approvals.get(0);

        boolean isEventOwner = mediaSupport.isOwner(event, userId);
        boolean isUploader = userId != null && userId.equals(approval.getUploaderUserId());
        boolean hasDeletePermission = userId != null && collaboratorService.hasPermission(eventId, userId, "canDeleteMedia");

        if (!isEventOwner && !isUploader && !hasDeletePermission) {
            throw new ForbiddenOperationException("You do not have permission to delete media from this event");
        }

        String actorDisplayName = userIntegrationService.getUserDisplayName(userId);
        try {
            mediaServiceClient.deleteMedia(mediaId, event.getOwnerUserId(), actorDisplayName);
        } catch (FeignException.NotFound ex) {
            log.warn("Media {} already removed in MediaService: {}", mediaId, ex.getMessage());
        }

        Instant now = Instant.now();
        for (EventMediaApprovalDocument doc : approvals) {
            doc.setDeletedAt(now);
            doc.setUpdatedAt(now);
        }
        approvalRepository.saveAll(approvals);

        activityLogService.logActivity(EventActivityLogDocument.builder()
                .eventId(eventId)
                .eventTitle(event.getTitle())
                .ownerUserId(event.getOwnerUserId())
                .actorUserId(userId)
                .actorName(actorDisplayName)
                .actorRole(isEventOwner ? "OWNER" : (hasDeletePermission ? "COLLABORATOR" : "GUEST"))
                .actionType("MEDIA_DELETED")
                .details("Media deleted from event")
                .mediaId(mediaId)
                .timestamp(now)
                .build());

        return mediaMapper.toMessageResponse("Media deleted successfully");
    }

    private void compensateOrphanedUpload(String eventId, String mediaId, String userId, String ownerId, Exception cause) {
        log.error("Failed to persist event media metadata for {}. Compensating remote media: {}", mediaId, cause.getMessage());
        try {
            mediaServiceClient.deleteMedia(mediaId, ownerId);
        } catch (Exception cleanupError) {
            try {
                orphanedMediaLogRepository.save(OrphanedMediaLogDocument.builder()
                        .eventId(eventId)
                        .oldMediaId(mediaId)
                        .userId(userId)
                        .errorMessage(cleanupError.getMessage())
                        .createdAt(Instant.now())
                        .build());
            } catch (Exception orphanError) {
                log.error("Failed persisting orphaned media log for {}: {}", mediaId, orphanError.getMessage(), orphanError);
            }
        }
    }

    private ApprovalStatus determineModerationStatus(EventDocument event, String userId, String userEmail) {
        if (mediaSupport.isOwner(event, userId)) {
            return ApprovalStatus.APPROVED;
        }
        EventVisibility visibility = event.getVisibility() != null ? event.getVisibility() : EventVisibility.PRIVATE;
        EventDocument.EventCollaborator collaborator = mediaSupport.getCollaboratorIfExists(event, userId, userEmail);

        if (collaborator == null) {
            if (EventVisibility.PRIVATE == visibility) {
                throw new ForbiddenOperationException("Upload forbidden: Only event owner and collaborators can upload to private events.");
            }
            if (EventVisibility.PROTECTED == visibility && (userId == null || !accessService.isUserApproved(event.getId(), userId))) {
                throw new ForbiddenOperationException("Upload forbidden: You must request access to upload media to this protected event.");
            }
        }

        if (event.isModerationEnabled()) {
            if (collaborator != null) {
                if (Boolean.TRUE.equals(collaborator.getCanDirectUpload())) return ApprovalStatus.APPROVED;
                if (Boolean.TRUE.equals(collaborator.getCanUploadMedia())) return ApprovalStatus.PENDING;
                throw new ForbiddenOperationException("Upload forbidden: Your collaborator permissions do not allow uploads to this event.");
            }
            throw new ForbiddenOperationException("Upload forbidden: Moderation is enabled for this event. General uploads are blocked.");
        }

        return (collaborator != null && Boolean.TRUE.equals(collaborator.getCanDirectUpload()))
                ? ApprovalStatus.APPROVED
                : ApprovalStatus.PENDING;
    }

    private void requireMediaReadAccess(EventDocument event, String userId) {
        if (EventVisibility.PRIVATE == event.getVisibility()
                && !mediaSupport.isOwner(event, userId)
                && !mediaSupport.isDocumentCollaborator(event, userId)) {
            throw new ForbiddenOperationException("You don't have permission to view media in this private event");
        }
        if (EventVisibility.PROTECTED == event.getVisibility()
                && !mediaSupport.isOwner(event, userId)
                && !mediaSupport.isDocumentCollaborator(event, userId)
                && (userId == null || !accessService.isUserApproved(event.getId(), userId))) {
            throw new ForbiddenOperationException("You don't have permission to access this protected event");
        }
    }

    private MediaType resolveContentType(String mediaId, String fallbackName) {
        String contentType = "application/octet-stream";
        try {
            MediaServiceResponse mediaDetails = mediaServiceClient.getMediaDetails(mediaId);
            String filename = mediaDetails != null && mediaDetails.originalFileName() != null
                    ? mediaDetails.originalFileName() : fallbackName;
            if (filename != null && !filename.isBlank()) {
                String fnType = contentTypeFromFilename(filename);
                if (!"application/octet-stream".equals(fnType)) {
                    contentType = fnType;
                } else if (mediaDetails != null && mediaDetails.mimeType() != null && !mediaDetails.mimeType().isBlank()) {
                    contentType = mediaDetails.mimeType();
                }
            } else if (mediaDetails != null && mediaDetails.mimeType() != null && !mediaDetails.mimeType().isBlank()) {
                contentType = mediaDetails.mimeType();
            }
        } catch (Exception e) {
            log.warn("Could not resolve content type for {}: {}", mediaId, e.getMessage());
        }
        return MediaType.parseMediaType(contentType);
    }

    private String contentTypeFromFilename(String filename) {
        String nameLower = filename.toLowerCase(Locale.ROOT);
        if (nameLower.endsWith(".jpg") || nameLower.endsWith(".jpeg") || nameLower.endsWith(".jfif")) return "image/jpeg";
        if (nameLower.endsWith(".png")) return "image/png";
        if (nameLower.endsWith(".gif")) return "image/gif";
        if (nameLower.endsWith(".webp")) return "image/webp";
        if (nameLower.endsWith(".mp4") || nameLower.endsWith(".m4v")) return "video/mp4";
        if (nameLower.endsWith(".webm")) return "video/webm";
        if (nameLower.endsWith(".mov")) return "video/quicktime";
        if (nameLower.endsWith(".avi")) return "video/x-msvideo";
        if (nameLower.endsWith(".mkv")) return "video/x-matroska";
        return "application/octet-stream";
    }

    private long resolveContentLength(Resource resource) {
        try {
            return resource.contentLength();
        } catch (IOException ex) {
            return -1L;
        }
    }

    private String extractMediaId(MediaServiceResponse mediaResponse) {
        if (mediaResponse == null || mediaResponse.resolvedMediaId() == null || mediaResponse.resolvedMediaId().isBlank()) {
            throw new DomainValidationException("Media upload did not return a media ID");
        }
        return mediaResponse.resolvedMediaId();
    }
}
