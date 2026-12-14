package com.example.Media.api.controller;

import com.example.Media.api.annotation.CurrentUserId;
import com.example.Media.api.dto.request.ChunkUploadInitRequest;
import com.example.Media.api.dto.response.ChunkUploadSessionResponse;
import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.application.service.interfaces.IChunkedUploadService;
import com.example.Media.shared.exception.DomainValidationException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

@RestController
@RequestMapping("/api/v1/media/uploads")
@RequiredArgsConstructor
public class ChunkedUploadController {

    private final IChunkedUploadService chunkedUploadService;

    @PostMapping("/init")
    public ResponseEntity<ChunkUploadSessionResponse> initSession(
            @CurrentUserId String userId,
            @Valid @RequestBody ChunkUploadInitRequest request) {
        request.setUserId(userId);
        if (request.getUploaderUserId() == null || request.getUploaderUserId().isBlank()) {
            request.setUploaderUserId(userId);
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(chunkedUploadService.initSession(request));
    }

    @PutMapping("/{sessionId}/chunks/{chunkIndex}")
    public ResponseEntity<ChunkUploadSessionResponse> uploadChunk(
            @CurrentUserId String userId,
            @PathVariable String sessionId,
            @PathVariable int chunkIndex,
            @RequestParam(value = "file", required = false) MultipartFile file,
            HttpServletRequest httpRequest) {
        try {
            if (file != null) {
                try (InputStream stream = file.getInputStream()) {
                    return ResponseEntity.ok(chunkedUploadService.uploadChunk(
                            sessionId, userId, chunkIndex, stream, file.getSize()));
                }
            }
            try (InputStream stream = httpRequest.getInputStream()) {
                return ResponseEntity.ok(chunkedUploadService.uploadChunk(
                        sessionId, userId, chunkIndex, stream, httpRequest.getContentLengthLong()));
            }
        } catch (IOException ex) {
            throw new DomainValidationException("Failed reading upload chunk stream: " + ex.getMessage());
        }
    }

    @GetMapping("/{sessionId}")
    public ResponseEntity<ChunkUploadSessionResponse> getSessionStatus(
            @CurrentUserId String userId,
            @PathVariable String sessionId) {
        return ResponseEntity.ok(chunkedUploadService.getSessionStatus(sessionId, userId));
    }

    @PostMapping("/{sessionId}/complete")
    public ResponseEntity<MediaResponse> completeSession(
            @CurrentUserId String userId,
            @PathVariable String sessionId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(chunkedUploadService.completeSession(sessionId, userId));
    }

    @DeleteMapping("/{sessionId}")
    public ResponseEntity<Void> abortSession(
            @CurrentUserId String userId,
            @PathVariable String sessionId) {
        chunkedUploadService.abortSession(sessionId, userId);
        return ResponseEntity.noContent().build();
    }
}
