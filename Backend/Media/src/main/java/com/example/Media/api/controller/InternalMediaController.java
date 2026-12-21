package com.example.Media.api.controller;

import com.example.Media.api.dto.request.ChunkUploadInitRequest;
import com.example.Media.api.dto.response.BulkPermanentDeleteResponse;
import com.example.Media.api.dto.response.ChunkUploadSessionResponse;
import com.example.Media.api.dto.response.MediaDeleteResponse;
import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.application.service.interfaces.IChunkedUploadService;
import com.example.Media.application.service.interfaces.IMediaService;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.UploaderRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/internal/api/v1/media")
@RequiredArgsConstructor
public class InternalMediaController {

    private final IMediaService mediaService;
    private final IChunkedUploadService chunkedUploadService;

    @PostMapping("/upload")
    public ResponseEntity<MediaResponse> upload(
            @RequestParam(required = false) String userId,
            @RequestHeader(value = "X-User-Id", required = false) String headerUserId,
            @RequestParam MediaDomain domain,
            @RequestParam(required = false) String entityRefId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String entityName,
            @RequestParam(required = false) String uploaderUserId,
            @RequestParam(required = false) String uploaderName,
            @RequestParam(required = false) UploaderRole uploaderRole,
            @RequestParam(required = false) ClassificationTag classificationTag) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mediaService.uploadMediaInternal(userId, headerUserId, domain, entityRefId, file,
                        entityName, uploaderUserId, uploaderName, uploaderRole, classificationTag));
    }

    @GetMapping("/{mediaId}")
    public ResponseEntity<?> getMedia(
            @PathVariable String mediaId,
            @RequestHeader(value = HttpHeaders.ACCEPT, required = false) String acceptHeader,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader,
            @RequestParam(value = "raw", required = false) Boolean raw) {
        return mediaService.getMediaResponse(mediaId, "SYSTEM", "INTERNAL", acceptHeader, rangeHeader, raw);
    }

    @DeleteMapping("/{mediaId}")
    public MediaDeleteResponse delete(
            @PathVariable String mediaId,
            @RequestParam(required = false) String userId,
            @RequestHeader(value = "X-User-Id", required = false) String headerUserId,
            @RequestParam(required = false) String deletedByName) {
        return mediaService.deleteMediaInternal(mediaId, userId, headerUserId, deletedByName);
    }

    @DeleteMapping("/bulk")
    public MediaDeleteResponse deleteBulk(
            @RequestBody List<String> mediaIds,
            @RequestParam(required = false) String userId,
            @RequestHeader(value = "X-User-Id", required = false) String headerUserId) {
        return mediaService.deleteMediaBulkInternal(mediaIds, userId, headerUserId);
    }

    @PostMapping("/{mediaId}/restore")
    public MediaResponse restore(@PathVariable String mediaId, @RequestParam String userId) {
        return mediaService.restoreMedia(mediaId, userId, "INTERNAL");
    }

    @DeleteMapping("/{mediaId}/permanent")
    public MediaDeleteResponse permanentDelete(@PathVariable String mediaId, @RequestParam String userId) {
        return mediaService.permanentlyDeleteMedia(mediaId, userId, "INTERNAL");
    }

    @PostMapping("/bulk/permanent-delete")
    public BulkPermanentDeleteResponse permanentDeleteBulk(
            @RequestBody List<String> mediaIds,
            @RequestParam String userId) {
        return mediaService.permanentlyDeleteMediaBulk(mediaIds, userId, "INTERNAL");
    }

    @PutMapping("/{mediaId}/classify")
    public void reclassify(
            @PathVariable String mediaId,
            @RequestParam MediaDomain domain,
            @RequestParam(required = false) String entityRefId,
            @RequestParam(required = false) String entityName,
            @RequestParam(required = false) ClassificationTag classificationTag,
            @RequestParam(required = false) String ownerUserId) {
        mediaService.reclassifyMedia(mediaId, domain, entityRefId, entityName, classificationTag, ownerUserId);
    }

    @PostMapping("/{mediaId}/clone")
    public ResponseEntity<MediaResponse> cloneMedia(
            @PathVariable String mediaId,
            @RequestParam String targetUserId,
            @RequestParam MediaDomain targetDomain,
            @RequestParam(required = false) String targetEntityRefId,
            @RequestParam(required = false) String targetEntityName,
            @RequestParam(required = false) ClassificationTag classificationTag,
            @RequestParam(required = false) String uploaderUserId,
            @RequestParam(required = false) String uploaderName,
            @RequestParam(required = false) UploaderRole uploaderRole) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                mediaService.cloneMediaInternal(mediaId, targetUserId, targetDomain, targetEntityRefId,
                        targetEntityName, classificationTag, uploaderUserId, uploaderName, uploaderRole));
    }

    @PostMapping("/uploads/init")
    public ResponseEntity<ChunkUploadSessionResponse> initChunkUpload(
            @Valid @RequestBody ChunkUploadInitRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(chunkedUploadService.initSession(request));
    }

    @PostMapping("/uploads/{sessionId}/complete")
    public ResponseEntity<MediaResponse> completeChunkUpload(
            @PathVariable String sessionId,
            @RequestParam String userId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(chunkedUploadService.completeSession(sessionId, userId));
    }

    @DeleteMapping("/user/{userId}/purge")
    public ResponseEntity<Long> purgeAllUserMedia(@PathVariable String userId) {
        return ResponseEntity.ok(mediaService.purgeAllUserMediaInternal(userId));
    }
}
