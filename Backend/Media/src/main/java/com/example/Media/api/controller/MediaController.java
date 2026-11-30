package com.example.Media.api.controller;

import com.example.Media.api.annotation.CurrentUserId;
import com.example.Media.api.dto.response.HealthResponse;
import com.example.Media.api.dto.response.MediaDeleteResponse;
import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.application.service.interfaces.IMediaService;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.UploaderRole;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.NotEmpty;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Validated
@RestController
@RequestMapping("/api/v1/media")
@RequiredArgsConstructor
public class MediaController {

    private static final int MAX_LIST_PAGE_SIZE = 100;

    private final IMediaService mediaService;

    @PostMapping("/upload")
    @Operation(summary = "Upload media file with optional metadata and tags")
    public ResponseEntity<MediaResponse> uploadMedia(
            @CurrentUserId String userId,
            @RequestHeader(value = "X-User-Name", required = false) String callerName,
            @RequestParam("file") MultipartFile file,
            @RequestParam("domain") MediaDomain domain,
            @RequestParam(value = "entityRefId", required = false) String entityRefId,
            @RequestParam(value = "entityName", required = false) String entityName,
            @RequestParam(value = "customTags", required = false) List<String> customTags,
            @RequestParam(value = "classificationTag", required = false) ClassificationTag classificationTag) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mediaService.uploadMedia(userId, domain, entityRefId, file, entityName,
                        userId, callerName, UploaderRole.OWNER, customTags, classificationTag));
    }

    @PostMapping("/{mediaId}/restore")
    @Operation(summary = "Restore soft-deleted media file from Recycle Bin (same-day before 11:55 PM)")
    public ResponseEntity<MediaResponse> restoreMedia(
            @CurrentUserId String userId,
            @RequestHeader(value = "X-User-Role", defaultValue = "USER") String role,
            @PathVariable String mediaId) {
        return ResponseEntity.ok(mediaService.restoreMedia(mediaId, userId, role));
    }

    @DeleteMapping("/{mediaId}/permanent")
    @Operation(summary = "Permanently purge media file from physical storage")
    public ResponseEntity<MediaDeleteResponse> permanentlyDeleteMedia(
            @CurrentUserId String userId,
            @RequestHeader(value = "X-User-Role", defaultValue = "USER") String role,
            @PathVariable String mediaId) {
        return ResponseEntity.ok(mediaService.permanentlyDeleteMedia(mediaId, userId, role));
    }

    @GetMapping(value = "/{mediaId}")
    @Operation(summary = "Get media details or stream binary/range content")
    public ResponseEntity<?> getMedia(
            @PathVariable String mediaId,
            @CurrentUserId(required = false) String callerUserId,
            @RequestHeader(value = "X-User-Role", defaultValue = "USER") String role,
            @RequestHeader(value = HttpHeaders.ACCEPT, required = false) String acceptHeader,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader,
            @RequestParam(value = "raw", required = false) Boolean raw) {
        return mediaService.getMediaResponse(mediaId, callerUserId, role, acceptHeader, rangeHeader, raw);
    }

    @DeleteMapping("/{mediaId}")
    @Operation(summary = "Soft-delete media file into Recycle Bin")
    public ResponseEntity<MediaDeleteResponse> deleteMedia(
            @CurrentUserId String userId,
            @RequestHeader(value = "X-User-Role", defaultValue = "USER") String role,
            @RequestHeader(value = "X-User-Name", required = false) String deletedByName,
            @PathVariable String mediaId) {
        return ResponseEntity.ok(mediaService.deleteMedia(mediaId, userId, role, deletedByName));
    }

    @DeleteMapping("/bulk")
    @Operation(summary = "Bulk soft-delete media files into Recycle Bin")
    public ResponseEntity<MediaDeleteResponse> deleteMediaBulk(
            @CurrentUserId String userId,
            @RequestHeader(value = "X-User-Role", defaultValue = "USER") String role,
            @RequestBody @NotEmpty List<String> mediaIds) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(mediaService.deleteMediaBulk(mediaIds, userId, role));
    }

    @GetMapping("/user/{userId}")
    @Operation(summary = "List active media by user and optional domain (paginated)")
    public ResponseEntity<Page<MediaResponse>> listMediaByUserAndDomain(
            @PathVariable String userId,
            @CurrentUserId String callerUserId,
            @RequestHeader(value = "X-User-Role", defaultValue = "USER") String role,
            @RequestParam(value = "domain", required = false) MediaDomain domain,
            @PageableDefault(size = 50, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        int clampedSize = Math.min(MAX_LIST_PAGE_SIZE, Math.max(1, pageable.getPageSize()));
        Pageable safePageable = PageRequest.of(Math.max(0, pageable.getPageNumber()), clampedSize, pageable.getSort());
        return ResponseEntity.ok(mediaService.listAuthorizedMedia(userId, callerUserId, role, domain, safePageable));
    }

    @GetMapping("/health")
    @Operation(summary = "Health check")
    public ResponseEntity<HealthResponse> health() {
        return ResponseEntity.ok(mediaService.getHealth());
    }
}
