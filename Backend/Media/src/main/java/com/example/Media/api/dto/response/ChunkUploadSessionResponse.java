package com.example.Media.api.dto.response;

import com.example.Media.shared.enums.UploadSessionStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChunkUploadSessionResponse {
    private String sessionId;
    private UploadSessionStatus status;
    private long chunkSizeBytes;
    private int totalChunks;
    private List<Integer> uploadedChunks;
    private long declaredSizeBytes;
    private String originalFileName;
    private Instant expiresAt;
    private String batchId;
}
