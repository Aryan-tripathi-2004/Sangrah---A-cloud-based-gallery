package com.example.Media.infrastructure.storage;

import org.springframework.web.multipart.MultipartFile;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

public interface StorageProvider {

    /**
     * Save a file and return the storage key (path/reference)
     */
    String save(MultipartFile file) throws IOException;

    /**
     * Load a file by storage key as a Spring Resource
     */
    Resource load(String storageKey) throws IOException;

    /**
     * Delete a file by storage key
     */
    void delete(String storageKey) throws IOException;

    /**
     * Check if file exists
     */
    boolean exists(String storageKey);

    /**
     * Save a single chunk stream for a resumable upload session while enforcing a strict maximum byte bound.
     */
    long saveChunk(String tempDirKey, int chunkIndex, InputStream inputStream, long maxBytes) throws IOException;

    final class ChunkLimitExceededException extends IOException {
        public ChunkLimitExceededException(String message) {
            super(message);
        }
    }

    final class EmptyChunkException extends IOException {
        public EmptyChunkException(String message) {
            super(message);
        }
    }

    /**
     * Assemble all ordered chunks [0..totalChunks-1] into a finalized storage file and return its storage key.
     */
    String assembleChunks(String tempDirKey, int totalChunks, String originalFileName) throws IOException;

    /**
     * Remove temporary chunk directory and all partial chunk files.
     */
    void deleteChunkSession(String tempDirKey) throws IOException;

    /**
     * Duplicate an existing stored binary without re-uploading (used for Share to Event / clone).
     */
    String copyExisting(String sourceStorageKey, String originalFileName) throws IOException;

    /**
     * Resolve a storage key safely under the configured storage root.
     */
    Path resolvePath(String storageKey);
}
