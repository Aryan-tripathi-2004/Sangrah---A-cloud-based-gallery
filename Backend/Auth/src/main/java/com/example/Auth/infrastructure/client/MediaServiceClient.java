package com.example.Auth.infrastructure.client;

import com.example.Auth.infrastructure.client.dto.MediaUploadResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;

@FeignClient(name = "media-service-auth", url = "${media.service.url}")
public interface MediaServiceClient {

    @PostMapping(value = "/internal/api/v1/media/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    MediaUploadResponse uploadMedia(
            @RequestPart("file") MultipartFile file,
            @RequestParam("domain") String domain,
            @RequestParam(value = "entityRefId", required = false) String entityRefId,
            @RequestParam(value = "entityName", required = false) String entityName,
            @RequestParam(value = "uploaderUserId", required = false) String uploaderUserId,
            @RequestParam(value = "uploaderName", required = false) String uploaderName,
            @RequestParam(value = "uploaderRole", required = false) String uploaderRole,
            @RequestHeader("X-User-Id") String userId
    );

    @DeleteMapping("/internal/api/v1/media/{mediaId}")
    void deleteMedia(
            @PathVariable("mediaId") String mediaId,
            @RequestHeader("X-User-Id") String userId,
            @RequestParam(value = "deletedByName", required = false) String deletedByName
    );
}
