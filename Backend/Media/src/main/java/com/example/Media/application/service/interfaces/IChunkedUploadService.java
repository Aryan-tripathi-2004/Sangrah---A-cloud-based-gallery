package com.example.Media.application.service.interfaces;

import com.example.Media.api.dto.request.ChunkUploadInitRequest;
import com.example.Media.api.dto.response.ChunkUploadSessionResponse;
import com.example.Media.api.dto.response.MediaResponse;

import java.io.InputStream;

public interface IChunkedUploadService {

    ChunkUploadSessionResponse initSession(ChunkUploadInitRequest request);

    ChunkUploadSessionResponse uploadChunk(String sessionId, String userId, int chunkIndex,
                                           InputStream chunkStream, long contentLength);

    ChunkUploadSessionResponse getSessionStatus(String sessionId, String userId);

    MediaResponse completeSession(String sessionId, String userId);

    void abortSession(String sessionId, String userId);
}
