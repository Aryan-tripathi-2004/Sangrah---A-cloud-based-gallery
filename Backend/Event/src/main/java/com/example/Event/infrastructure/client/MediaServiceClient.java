package com.example.Event.infrastructure.client;

import com.example.Event.api.dto.response.EventChunkUploadSessionResponse;
import com.example.Event.infrastructure.client.dto.BulkPermanentDeleteResponse;
import com.example.Event.infrastructure.client.dto.InternalChunkUploadInitRequest;
import com.example.Event.infrastructure.client.dto.MediaDeleteResponse;
import com.example.Event.infrastructure.client.dto.MediaServiceResponse;
import com.example.Event.shared.enums.MediaDomain;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@FeignClient(name = "media-service-event", url = "${media.service.url}")
public interface MediaServiceClient {

    @PostMapping(value = "/internal/api/v1/media/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    MediaServiceResponse uploadMedia(
            @RequestPart("file") MultipartFile file,
            @RequestParam("domain") MediaDomain domain,
            @RequestParam(value = "entityRefId", required = false) String entityRefId,
            @RequestParam(value = "entityName", required = false) String entityName,
            @RequestParam(value = "uploaderUserId", required = false) String uploaderUserId,
            @RequestParam(value = "uploaderName", required = false) String uploaderName,
            @RequestParam(value = "uploaderRole", required = false) String uploaderRole,
            @RequestParam(value = "classificationTag", required = false) String classificationTag,
            @RequestHeader("X-User-Id") String userId
    );

    default MediaServiceResponse uploadMedia(
            MultipartFile file,
            MediaDomain domain,
            String entityRefId,
            String entityName,
            String uploaderUserId,
            String uploaderName,
            String uploaderRole,
            String userId) {
        return uploadMedia(file, domain, entityRefId, entityName, uploaderUserId, uploaderName, uploaderRole, null, userId);
    }

    @GetMapping(value = "/internal/api/v1/media/{mediaId}", headers = "Accept=application/json")
    MediaServiceResponse getMediaDetails(@PathVariable("mediaId") String mediaId);

    @DeleteMapping("/internal/api/v1/media/{mediaId}")
    MediaDeleteResponse deleteMedia(
            @PathVariable("mediaId") String mediaId,
            @RequestParam("userId") String userId,
            @RequestParam(value = "deletedByName", required = false) String deletedByName
    );

    default MediaDeleteResponse deleteMedia(String mediaId, String userId) {
        return deleteMedia(mediaId, userId, null);
    }

    @PostMapping("/internal/api/v1/media/{mediaId}/restore")
    MediaServiceResponse restoreMedia(
            @PathVariable("mediaId") String mediaId,
            @RequestParam("userId") String userId
    );

    @DeleteMapping("/internal/api/v1/media/bulk")
    MediaDeleteResponse deleteMediaBulk(
            @RequestBody List<String> mediaIds,
            @RequestParam("userId") String userId
    );

    @DeleteMapping("/internal/api/v1/media/{mediaId}/permanent")
    MediaDeleteResponse permanentlyDeleteMedia(
            @PathVariable("mediaId") String mediaId,
            @RequestParam("userId") String userId
    );

    @PostMapping("/internal/api/v1/media/bulk/permanent-delete")
    BulkPermanentDeleteResponse permanentlyDeleteMediaBulk(
            @RequestBody List<String> mediaIds,
            @RequestParam("userId") String userId
    );

    @PostMapping("/internal/api/v1/media/{mediaId}/clone")
    MediaServiceResponse cloneMedia(
            @PathVariable("mediaId") String mediaId,
            @RequestParam("targetUserId") String targetUserId,
            @RequestParam("targetDomain") MediaDomain targetDomain,
            @RequestParam(value = "targetEntityRefId", required = false) String targetEntityRefId,
            @RequestParam(value = "targetEntityName", required = false) String targetEntityName,
            @RequestParam(value = "classificationTag", required = false) String classificationTag,
            @RequestParam(value = "uploaderUserId", required = false) String uploaderUserId,
            @RequestParam(value = "uploaderName", required = false) String uploaderName,
            @RequestParam(value = "uploaderRole", required = false) String uploaderRole
    );

    @PostMapping("/internal/api/v1/media/uploads/init")
    EventChunkUploadSessionResponse initChunkUpload(
            @RequestBody InternalChunkUploadInitRequest request
    );

    @PostMapping("/internal/api/v1/media/uploads/{sessionId}/complete")
    MediaServiceResponse completeChunkUpload(
            @PathVariable("sessionId") String sessionId,
            @RequestParam("userId") String userId
    );

    @GetMapping(value = "/internal/api/v1/media/{mediaId}", headers = "Accept=application/octet-stream")
    byte[] getMediaFile(
            @PathVariable("mediaId") String mediaId,
            @RequestHeader(value = "X-User-Id", required = false) String userId
    );
}
