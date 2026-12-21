package com.example.Gallery.infrastructure.client;

import com.example.Gallery.api.dto.response.GalleryChunkUploadSessionResponse;
import com.example.Gallery.infrastructure.client.dto.ChunkUploadInitInternalRequest;
import com.example.Gallery.infrastructure.client.dto.MediaServiceDeleteResponse;
import com.example.Gallery.infrastructure.client.dto.MediaServiceDetailResponse;
import com.example.Gallery.infrastructure.client.dto.MediaServiceStorageUsageResponse;
import com.example.Gallery.infrastructure.client.dto.MediaServiceUploadResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@FeignClient(name = "media-service", url = "${media.service.url}")
public interface MediaServiceClient {

    @PostMapping(value = "/internal/api/v1/media/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    MediaServiceUploadResponse uploadMedia(
            @RequestPart("file") MultipartFile file,
            @RequestParam("domain") String domain,
            @RequestParam(value = "entityRefId", required = false) String entityRefId,
            @RequestHeader("X-User-Id") String userId
    );

    @GetMapping(value = "/internal/api/v1/media/{mediaId}", headers = "Accept=application/json")
    MediaServiceDetailResponse getMediaDetails(@PathVariable("mediaId") String mediaId);

    @DeleteMapping("/internal/api/v1/media/{mediaId}")
    MediaServiceDeleteResponse deleteMedia(
            @PathVariable("mediaId") String mediaId,
            @RequestHeader("X-User-Id") String userId
    );

    @PostMapping("/internal/api/v1/media/{mediaId}/restore")
    MediaServiceDetailResponse restoreMedia(
            @PathVariable("mediaId") String mediaId,
            @RequestParam("userId") String userId
    );

    @DeleteMapping("/internal/api/v1/media/{mediaId}/permanent")
    MediaServiceDeleteResponse permanentlyDeleteMedia(
            @PathVariable("mediaId") String mediaId,
            @RequestParam("userId") String userId
    );

    @PostMapping("/internal/api/v1/media/uploads/init")
    GalleryChunkUploadSessionResponse initChunkUpload(
            @RequestBody ChunkUploadInitInternalRequest request
    );

    @PostMapping("/internal/api/v1/media/uploads/{sessionId}/complete")
    MediaServiceDetailResponse completeChunkUpload(
            @PathVariable("sessionId") String sessionId,
            @RequestParam("userId") String userId
    );

    @GetMapping("/internal/api/v1/media/usage")
    MediaServiceStorageUsageResponse getStorageUsage(@RequestParam("userId") String userId);

    @GetMapping(value = "/internal/api/v1/media/{mediaId}", headers = "Accept=application/octet-stream")
    byte[] getMediaFile(
            @PathVariable("mediaId") String mediaId,
            @RequestHeader("X-User-Id") String userId
    );
}
