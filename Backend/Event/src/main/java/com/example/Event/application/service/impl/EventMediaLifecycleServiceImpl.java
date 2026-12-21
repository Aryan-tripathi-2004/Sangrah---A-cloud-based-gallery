package com.example.Event.application.service.impl;

import com.example.Event.api.dto.request.EventChunkUploadInitRequest;
import com.example.Event.api.dto.response.BulkEventMediaDeleteResponse;
import com.example.Event.api.dto.response.EventChunkUploadSessionResponse;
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
import com.example.Event.application.service.upload.MediaUploadPermissionResolver;
import com.example.Event.application.service.upload.UploadContext;
import com.example.Event.infrastructure.client.MediaServiceClient;
import com.example.Event.infrastructure.client.MediaStreamProxyClient;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.client.dto.InternalChunkUploadInitRequest;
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
import com.example.Event.shared.util.PurgeWindowGuard;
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
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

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
    private final MediaStreamProxyClient mediaStreamProxyClient;
    private final PurgeWindowGuard purgeWindowGuard;
    private final MediaUploadPermissionResolver permissionResolver;

    private record AuthorizedEventMedia(EventDocument event, EventMediaApprovalDocument approval) {}

    private AuthorizedEventMedia authorizeEventMediaRead(String eventId, String mediaId, String userId) {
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
        return new AuthorizedEventMedia(event, approval);
    }

    @Override
    public EventMediaFileResponse getMediaFile(String eventId, String mediaId, String userId) {
        AuthorizedEventMedia auth = authorizeEventMediaRead(eventId, mediaId, userId);

        byte[] fileBytes;
        try {
            fileBytes = mediaServiceClient.getMediaFile(mediaId, auth.event().getOwnerUserId());
        } catch (FeignException.NotFound ex) {
            log.warn("Media {} not found or permanently deleted in MediaService: {}", mediaId, ex.getMessage());
            approvalRepository.delete(auth.approval());
            throw new ResourceNotFoundException("Media not found or permanently deleted: " + mediaId);
        }
        return mediaMapper.toFileResponse(fileBytes, resolveContentType(mediaId, auth.approval().getFileName()));
    }

    @Override
    public ResponseEntity<?> getMediaResponse(String eventId, String mediaId, String acceptHeader, String rangeHeader, String userId) {
        if (acceptHeader != null && acceptHeader.contains(MediaType.APPLICATION_JSON_VALUE)
                && !acceptHeader.contains("image/") && !acceptHeader.contains("video/") && !acceptHeader.contains("*/*")) {
            return ResponseEntity.ok(mediaQueryService.getAuthorizedMediaDetails(eventId, mediaId, userId));
        }

        AuthorizedEventMedia auth = authorizeEventMediaRead(eventId, mediaId, userId);
        try {
            return mediaStreamProxyClient.streamFromMediaService(
                    mediaId, auth.event().getOwnerUserId(), rangeHeader, true);
        } catch (ResourceNotFoundException ex) {
            log.warn("Media {} not found or permanently deleted in MediaService: {}", mediaId, ex.getMessage());
            approvalRepository.delete(auth.approval());
            throw ex;
        }
    }

    @Override
    public EventMediaUploadResponse uploadMedia(String eventId, MultipartFile file, String userId, String userEmail) {
        if (file == null || file.isEmpty()) {
            throw new DomainValidationException("File is empty");
        }

        EventDocument event = mediaSupport.requireEvent(eventId);
        ApprovalStatus approvalStatus = determineModerationStatus(event, userId);
        String storageOwnerUserId = event.getOwnerUserId();
        String uploaderRole = mediaSupport.resolveActorRole(event, userId);

        MediaServiceResponse mediaResponse = mediaServiceClient.uploadMedia(
                file, MediaDomain.EVENTS, eventId, event.getTitle(), userId, userEmail, uploaderRole, storageOwnerUserId);
        String mediaId = extractMediaId(mediaResponse);
        return registerUploadedMedia(
                event, mediaId, file.getOriginalFilename(), file.getContentType(), file.getSize(),
                userId, uploaderRole, approvalStatus);
    }

    @Override
    public EventChunkUploadSessionResponse initChunkUpload(
            String eventId, EventChunkUploadInitRequest request, String userId, String userEmail) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        determineModerationStatus(event, userId);
        String uploaderRole = mediaSupport.resolveActorRole(event, userId);
        String uploaderName = userIntegrationService.getUserDisplayName(userId);

        InternalChunkUploadInitRequest payload = new InternalChunkUploadInitRequest(
                event.getOwnerUserId(),
                "EVENTS",
                eventId,
                event.getTitle(),
                "EVENT_MEDIA",
                request.originalFileName(),
                request.declaredMimeType() != null ? request.declaredMimeType() : "",
                request.declaredSizeBytes(),
                userId,
                uploaderName,
                uploaderRole
        );
        return mediaServiceClient.initChunkUpload(payload);
    }

    @Override
    public EventMediaUploadResponse completeChunkUpload(
            String eventId, String sessionId, String userId, String userEmail) {
        EventDocument event = mediaSupport.requireEvent(eventId);
        ApprovalStatus approvalStatus = determineModerationStatus(event, userId);
        String uploaderRole = mediaSupport.resolveActorRole(event, userId);

        MediaServiceResponse mediaResponse = mediaServiceClient.completeChunkUpload(sessionId, event.getOwnerUserId());
        String mediaId = extractMediaId(mediaResponse);
        long sizeBytes = mediaResponse.sizeBytes() != null ? mediaResponse.sizeBytes() : 0L;
        return registerUploadedMedia(
                event, mediaId, mediaResponse.resolvedTitle(), mediaResponse.mimeType(), sizeBytes,
                userId, uploaderRole, approvalStatus);
    }

    private EventMediaUploadResponse registerUploadedMedia(
            EventDocument event, String mediaId, String originalFilename, String contentType,
            long sizeBytes, String userId, String uploaderRole, ApprovalStatus approvalStatus) {
        String eventId = event.getId();
        boolean isPending = ApprovalStatus.PENDING == approvalStatus;
        try {
            String detectedMediaType = mediaSupport.detectIsVideo(null, contentType, originalFilename) ? "VIDEO" : "IMAGE";
            moderationService.createMedia(
                    eventId, mediaId, userId, isPending, originalFilename, contentType, detectedMediaType, sizeBytes);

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
                    .sizeBytes(sizeBytes)
                    .signedSizeDeltaBytes(sizeBytes)
                    .timestamp(Instant.now())
                    .build());
        } catch (Exception ex) {
            compensateOrphanedUpload(eventId, mediaId, userId, event.getOwnerUserId(), ex);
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
        BulkEventMediaDeleteResponse result = bulkDeleteMedia(eventId, List.of(mediaId), userId);
        return mediaMapper.toMessageResponse(result.deletedCount() > 0 ? "Media deleted successfully" : result.message());
    }

    @Override
    public BulkEventMediaDeleteResponse bulkDeleteMedia(String eventId, List<String> rawMediaIds, String userId) {
        if (userId == null || userId.isBlank()) {
            throw new ForbiddenOperationException("Authenticated user identity is required to delete event media");
        }
        List<String> uniqueMediaIds = normalizeDistinctMediaIds(rawMediaIds);
        EventDocument event = mediaSupport.requireEvent(eventId);
        purgeWindowGuard.assertNotInNightlyPurgeWindow("Deleting event media");

        boolean isEventOwner = mediaSupport.isOwner(event, userId);
        boolean hasDeletePermission = collaboratorService.hasPermission(eventId, userId, "canDeleteMedia");

        List<EventMediaApprovalDocument> approvalsToDelete = new ArrayList<>();
        List<EventMediaApprovalDocument> primaryApprovals = new ArrayList<>();

        // Fail closed before any mutation: every selected media item must exist and be authorized for this user.
        for (String mediaId : uniqueMediaIds) {
            List<EventMediaApprovalDocument> approvals =
                    approvalRepository.findByEventIdAndMediaIdAndDeletedAtIsNullOrderByStatusAsc(eventId, mediaId);
            if (approvals.isEmpty()) {
                throw new ResourceNotFoundException("Media not found in event: " + mediaId);
            }
            EventMediaApprovalDocument primary = approvals.get(0);
            boolean isUploader = userId.equals(primary.getUploaderUserId());
            if (!isEventOwner && !isUploader && !hasDeletePermission) {
                throw new ForbiddenOperationException("You do not have permission to delete one or more selected media items");
            }
            approvalsToDelete.addAll(approvals);
            primaryApprovals.add(primary);
        }

        String actorDisplayName = userIntegrationService.getUserDisplayName(userId);
        try {
            if (uniqueMediaIds.size() == 1) {
                mediaServiceClient.deleteMedia(uniqueMediaIds.get(0), event.getOwnerUserId(), actorDisplayName);
            } else {
                mediaServiceClient.deleteMediaBulk(uniqueMediaIds, event.getOwnerUserId());
            }
        } catch (FeignException.NotFound ex) {
            log.warn("One or more event media items already removed in MediaService ({}): {}", uniqueMediaIds.size(), ex.getMessage());
        }

        Instant now = Instant.now();
        for (EventMediaApprovalDocument doc : approvalsToDelete) {
            doc.setDeletedAt(now);
            doc.setUpdatedAt(now);
        }
        approvalRepository.saveAll(approvalsToDelete);

        String actorRole = isEventOwner ? "OWNER" : (hasDeletePermission ? "COLLABORATOR" : "GUEST");
        for (EventMediaApprovalDocument deletedItem : primaryApprovals) {
            long bytes = deletedItem.getSizeBytes() != null ? Math.max(0L, deletedItem.getSizeBytes()) : 0L;
            String fileName = deletedItem.getFileName();
            activityLogService.logActivity(EventActivityLogDocument.builder()
                    .eventId(eventId)
                    .eventTitle(event.getTitle())
                    .ownerUserId(event.getOwnerUserId())
                    .actorUserId(userId)
                    .actorName(actorDisplayName)
                    .actorRole(actorRole)
                    .actionType("MEDIA_DELETED")
                    .details(fileName != null && !fileName.isBlank()
                            ? "Deleted " + fileName + " from event"
                            : "Media deleted from event")
                    .mediaId(deletedItem.getMediaId())
                    .fileName(fileName)
                    .mediaType(deletedItem.getMediaType())
                    .sizeBytes(bytes)
                    .signedSizeDeltaBytes(bytes > 0L ? -bytes : null)
                    .timestamp(now)
                    .build());
        }

        String summary = uniqueMediaIds.size() == 1
                ? "Media deleted successfully"
                : uniqueMediaIds.size() + " media item(s) deleted successfully";
        return new BulkEventMediaDeleteResponse(uniqueMediaIds.size(), uniqueMediaIds, summary);
    }

    @Override
    public ResponseEntity<StreamingResponseBody> bulkDownloadZip(String eventId, List<String> rawMediaIds, String userId) {
        List<String> uniqueMediaIds = normalizeDistinctMediaIds(rawMediaIds);
        List<AuthorizedEventMedia> authorizedItems = new ArrayList<>(uniqueMediaIds.size());
        for (String mediaId : uniqueMediaIds) {
            authorizedItems.add(authorizeEventMediaRead(eventId, mediaId, userId));
        }

        StreamingResponseBody zipBody = outputStream -> {
            Set<String> usedNames = new HashSet<>();
            try (ZipOutputStream zos = new ZipOutputStream(outputStream)) {
                for (AuthorizedEventMedia item : authorizedItems) {
                    String safeName = deduplicateEntryName(
                            sanitizeFileName(item.approval().getFileName(), item.approval().getMediaId()),
                            usedNames);
                    zos.putNextEntry(new ZipEntry(safeName));
                    try (InputStream mediaStream = mediaStreamProxyClient.openStreamForZip(
                            item.approval().getMediaId(), item.event().getOwnerUserId())) {
                        mediaStream.transferTo(zos);
                    }
                    zos.closeEntry();
                }
                zos.finish();
            }
        };

        ContentDisposition disposition = ContentDisposition.attachment()
                .filename("sangrah-event-selection.zip", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CONTENT_TYPE, "application/zip")
                .body(zipBody);
    }

    private List<String> normalizeDistinctMediaIds(List<String> rawMediaIds) {
        if (rawMediaIds == null || rawMediaIds.isEmpty()) {
            throw new DomainValidationException("At least one mediaId is required");
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String raw : rawMediaIds) {
            if (raw != null && !raw.isBlank()) {
                unique.add(raw.trim());
            }
        }
        if (unique.isEmpty()) {
            throw new DomainValidationException("At least one valid mediaId is required");
        }
        if (unique.size() > 100) {
            throw new DomainValidationException("Cannot process more than 100 media items per request");
        }
        return List.copyOf(unique);
    }

    private String sanitizeFileName(String rawName, String fallbackId) {
        String candidate = (rawName == null || rawName.isBlank())
                ? (fallbackId != null && !fallbackId.isBlank() ? fallbackId : "media_file")
                : rawName;
        String normalized = candidate.replace('\\', '/');
        String base = normalized.substring(normalized.lastIndexOf('/') + 1)
                .replaceAll("[\\r\\n\\t\\p{Cntrl}\"]", "")
                .trim();
        return base.isBlank() ? "media_file" : base;
    }

    private String deduplicateEntryName(String baseName, Set<String> usedNames) {
        if (usedNames.add(baseName)) {
            return baseName;
        }
        int dotIdx = baseName.lastIndexOf('.');
        String stem = dotIdx > 0 ? baseName.substring(0, dotIdx) : baseName;
        String ext = dotIdx > 0 ? baseName.substring(dotIdx) : "";
        int seq = 1;
        String candidate;
        do {
            candidate = stem + "_" + seq++ + ext;
        } while (!usedNames.add(candidate));
        return candidate;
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

    private ApprovalStatus determineModerationStatus(EventDocument event, String userId) {
        if (userId == null || userId.isBlank()) {
            throw new ForbiddenOperationException("Upload forbidden: Authenticated user identity is required to upload media.");
        }
        boolean owner = mediaSupport.isOwner(event, userId);
        EventDocument.EventCollaborator collaborator = owner ? null : mediaSupport.getCollaboratorIfExists(event, userId);
        if (!owner && collaborator == null) {
            enforceVisibilityAccess(event, userId);
        }
        return permissionResolver.resolve(new UploadContext(event, userId, collaborator));
    }

    private void enforceVisibilityAccess(EventDocument event, String userId) {
        EventVisibility visibility = event.getVisibility() != null ? event.getVisibility() : EventVisibility.PRIVATE;
        if (EventVisibility.PRIVATE == visibility) {
            throw new ForbiddenOperationException(
                    "Upload forbidden: Only event owner and collaborators can upload to private events.");
        }
        if (EventVisibility.PROTECTED == visibility && !accessService.isUserApproved(event.getId(), userId)) {
            throw new ForbiddenOperationException(
                    "Upload forbidden: You must request access to upload media to this protected event.");
        }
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
