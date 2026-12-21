package com.example.Event.api.dto.response;

import java.time.Instant;
import java.util.List;

public record EventChunkUploadSessionResponse(
        String sessionId,
        String status,
        long chunkSizeBytes,
        int totalChunks,
        List<Integer> uploadedChunks,
        long declaredSizeBytes,
        String originalFileName,
        Instant expiresAt,
        String batchId
) {}
