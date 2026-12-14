package com.example.Gallery.api.controller;

import com.example.Gallery.api.annotation.CurrentUserId;
import com.example.Gallery.api.dto.request.BulkMediaActionRequest;
import com.example.Gallery.api.dto.request.GalleryChunkUploadInitRequest;
import com.example.Gallery.api.dto.request.ShareToEventRequest;
import com.example.Gallery.api.dto.request.UpdateGalleryMediaRequest;
import com.example.Gallery.api.dto.response.GalleryChunkUploadSessionResponse;
import com.example.Gallery.api.dto.response.GalleryCountsResponse;
import com.example.Gallery.api.dto.response.GalleryMediaListResponse;
import com.example.Gallery.api.dto.response.HealthResponse;
import com.example.Gallery.api.dto.response.MediaDeleteResponse;
import com.example.Gallery.api.dto.response.MediaItemResponse;
import com.example.Gallery.api.dto.response.ShareToEventResponse;
import com.example.Gallery.api.dto.response.StorageUsageResponse;
import com.example.Gallery.application.service.interfaces.IGalleryMediaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.time.Instant;

@Slf4j
@RestController
@RequestMapping("/api/v1/gallery")
@RequiredArgsConstructor
@Tag(name = "Gallery Media", description = "Gallery media management endpoints")
public class GalleryMediaController {

    private final IGalleryMediaService mediaService;

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload media file", description = "Upload image or video to personal gallery")
    public ResponseEntity<MediaItemResponse> uploadMedia(
            @RequestParam("file") MultipartFile file,
            @CurrentUserId String userId) {

        log.info("📤 Upload request for user: {}, filename: {}", userId, file.getOriginalFilename());
        MediaItemResponse response = mediaService.uploadMedia(userId, file);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/uploads/init")
    @Operation(summary = "Initialize chunked upload up to 10 GB")
    public ResponseEntity<GalleryChunkUploadSessionResponse> initChunkUpload(
            @CurrentUserId String userId,
            @Valid @RequestBody GalleryChunkUploadInitRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mediaService.initChunkUpload(userId, request));
    }

    @PostMapping("/uploads/{sessionId}/complete")
    @Operation(summary = "Complete chunked upload and register Gallery item")
    public ResponseEntity<MediaItemResponse> completeChunkUpload(
            @CurrentUserId String userId,
            @PathVariable String sessionId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mediaService.completeChunkUpload(userId, sessionId));
    }

    @GetMapping("/counts")
    @Operation(summary = "Get sidebar category counts for Photos, Videos, Favorites, Trash")
    public ResponseEntity<GalleryCountsResponse> getCounts(@CurrentUserId String userId) {
        return ResponseEntity.ok(mediaService.getCounts(userId));
    }

    @GetMapping("/media")
    @Operation(summary = "List media", description = "Filter, sort, and paginate Gallery media across Photos, Videos, Favorites, and Trash")
    public ResponseEntity<GalleryMediaListResponse> listMedia(
            @CurrentUserId String userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Boolean favoritesOnly,
            @RequestParam(required = false) Boolean trashed,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "newest") String sort) {
        return ResponseEntity.ok(mediaService.listUserMedia(
                userId, page, size, type, favoritesOnly, trashed, startDate, endDate, sort));
    }

    @GetMapping(value = "/media/{mediaId}")
    @Operation(summary = "Get media details or file stream", description = "Get detailed information or download/stream the file.")
    public ResponseEntity<?> getMedia(
            @PathVariable String mediaId,
            @CurrentUserId String userId,
            @RequestHeader(value = HttpHeaders.ACCEPT, required = false) String acceptHeader,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader,
            @RequestParam(value = "raw", required = false) Boolean raw) {

        log.info("🔍 Get media {} for user: {} (Accept: {}, Range: {}, raw: {})", mediaId, userId, acceptHeader, rangeHeader, raw);
        return mediaService.getMediaResponse(userId, mediaId, acceptHeader, rangeHeader, raw);
    }

    @PatchMapping("/media/{mediaId}")
    @Operation(summary = "Update gallery media description, favorite status, or tags")
    public ResponseEntity<MediaItemResponse> updateMediaMetadata(
            @PathVariable String mediaId,
            @CurrentUserId String userId,
            @RequestBody UpdateGalleryMediaRequest request) {
        return ResponseEntity.ok(mediaService.updateMediaMetadata(userId, mediaId, request));
    }

    @DeleteMapping("/media/{mediaId}")
    @Operation(summary = "Soft delete media to Trash (subject to 11:55 PM IST cutoff)")
    public ResponseEntity<MediaDeleteResponse> deleteMedia(
            @PathVariable String mediaId,
            @CurrentUserId String userId) {

        log.info("🗑️ Delete media {} for user: {}", mediaId, userId);
        return ResponseEntity.ok(mediaService.deleteMedia(userId, mediaId));
    }

    @PostMapping("/media/{mediaId}/restore")
    @Operation(summary = "Restore gallery media from Trash before 11:55 PM IST")
    public ResponseEntity<MediaItemResponse> restoreMedia(
            @PathVariable String mediaId,
            @CurrentUserId String userId) {
        mediaService.restoreMedia(mediaId, userId);
        return ResponseEntity.ok(mediaService.getMedia(userId, mediaId));
    }

    @DeleteMapping("/media/{mediaId}/permanent")
    @Operation(summary = "Permanently delete gallery media immediately (available 24/7)")
    public ResponseEntity<MediaDeleteResponse> permanentlyDeleteMedia(
            @PathVariable String mediaId,
            @CurrentUserId String userId) {
        return ResponseEntity.ok(mediaService.permanentlyDeleteMedia(userId, mediaId));
    }

    @PostMapping("/media/{mediaId}/share-to-event")
    @Operation(summary = "Share a personal gallery item into an accessible Event without re-uploading")
    public ResponseEntity<ShareToEventResponse> shareToEvent(
            @PathVariable String mediaId,
            @CurrentUserId String userId,
            @Valid @RequestBody ShareToEventRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mediaService.shareToEvent(userId, mediaId, request));
    }

    @PostMapping("/media/bulk/favorite")
    public ResponseEntity<MediaDeleteResponse> bulkFavorite(
            @CurrentUserId String userId,
            @Valid @RequestBody BulkMediaActionRequest request) {
        return ResponseEntity.ok(mediaService.bulkFavorite(userId, request));
    }

    @PostMapping("/media/bulk/delete")
    public ResponseEntity<MediaDeleteResponse> bulkDelete(
            @CurrentUserId String userId,
            @Valid @RequestBody BulkMediaActionRequest request) {
        return ResponseEntity.ok(mediaService.bulkDelete(userId, request));
    }

    @PostMapping("/media/bulk/restore")
    public ResponseEntity<MediaDeleteResponse> bulkRestore(
            @CurrentUserId String userId,
            @Valid @RequestBody BulkMediaActionRequest request) {
        return ResponseEntity.ok(mediaService.bulkRestore(userId, request));
    }

    @PostMapping("/media/bulk/permanent")
    public ResponseEntity<MediaDeleteResponse> bulkPermanentDelete(
            @CurrentUserId String userId,
            @Valid @RequestBody BulkMediaActionRequest request) {
        return ResponseEntity.ok(mediaService.bulkPermanentDelete(userId, request));
    }

    @PostMapping("/media/bulk/download")
    @Operation(summary = "Stream selected media files as a ZIP archive")
    public ResponseEntity<StreamingResponseBody> bulkDownloadZip(
            @CurrentUserId String userId,
            @Valid @RequestBody BulkMediaActionRequest request) {
        return mediaService.bulkDownloadZip(userId, request);
    }

    @GetMapping("/usage")
    @Operation(summary = "Get storage usage", description = "Calculate total storage used by user and quota percentage")
    public ResponseEntity<StorageUsageResponse> getUsage(@CurrentUserId String userId) {
        log.info("📊 Get storage usage for user: {}", userId);
        return ResponseEntity.ok(mediaService.getStorageUsage(userId));
    }

    @GetMapping("/health")
    @Operation(summary = "Health check")
    public ResponseEntity<HealthResponse> health() {
        return ResponseEntity.ok(new HealthResponse("UP"));
    }
}
