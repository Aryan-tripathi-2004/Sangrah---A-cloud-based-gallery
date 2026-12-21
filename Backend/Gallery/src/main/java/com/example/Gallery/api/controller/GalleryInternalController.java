package com.example.Gallery.api.controller;

import com.example.Gallery.application.service.interfaces.IGalleryMediaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/internal/api/v1/gallery")
@RequiredArgsConstructor
@Tag(name = "Internal Gallery", description = "Internal communication endpoints for Billing and Media coordination")
public class GalleryInternalController {

    private final IGalleryMediaService galleryMediaService;

    @PostMapping("/media/{mediaId}/restore")
    @Operation(summary = "Internal restore gallery media from Recycle Bin")
    public ResponseEntity<Void> restoreGalleryMedia(
            @PathVariable String mediaId,
            @RequestParam String userId) {
        log.info("♻️ [INTERNAL] Restore gallery media request {} for user: {}", mediaId, userId);
        galleryMediaService.restoreMedia(mediaId, userId);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/user/{userId}")
    @Operation(summary = "Purge all Gallery metadata for permanently deleted user account")
    public ResponseEntity<Void> purgeUserGalleryData(@PathVariable String userId) {
        galleryMediaService.purgeUserGalleryData(userId);
        return ResponseEntity.noContent().build();
    }
}
