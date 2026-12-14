package com.example.Media.infrastructure.storage;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.UUID;

@Slf4j
@Component
public class LocalFileSystemStorageProvider implements StorageProvider {

    @Value("${sangrah.storage.root}")
    private String storageRoot;

    @Value("${sangrah.storage.temp-root:./storage/chunks}")
    private String storageTempRoot;

    @PostConstruct
    public void init() {
        Path resolvedPath = Paths.get(storageRoot).toAbsolutePath().normalize();
        log.info("🔧 Media Storage initialized: {} → {}", storageRoot, resolvedPath);
    }

    @Override
    public String save(MultipartFile file) throws IOException {
        try {
            log.debug("📁 Saving file to local filesystem");

            Path storagePath = Paths.get(storageRoot).toAbsolutePath().normalize();
            Files.createDirectories(storagePath);

            // Discard the potentially malicious client filename completely
            // Generate a completely safe, server-controlled unique identifier
            String uniqueKey = UUID.randomUUID().toString();
            
            // Ensure the resolved path remains strictly within the intended storage boundary
            Path filePath = storagePath.resolve(uniqueKey).normalize();
            if (!filePath.startsWith(storagePath)) {
                throw new SecurityException("Path traversal attempt detected.");
            }

            file.transferTo(filePath.toFile());
            log.info("✅ File saved successfully: {} at {}", uniqueKey, filePath);

            return uniqueKey;

        } catch (IOException e) {
            log.error("❌ Failed to save file: {}", e.getMessage(), e);
            throw new IOException("Failed to save file securely.", e);
        }
    }

    @Override
    public Resource load(String storageKey) throws IOException {
        try {
            Path storagePath = Paths.get(storageRoot).toAbsolutePath().normalize();
            Path filePath = storagePath.resolve(storageKey).normalize();
            
            if (!filePath.startsWith(storagePath)) {
                throw new SecurityException("Path traversal attempt detected.");
            }

            if (!Files.exists(filePath)) {
                log.warn("⚠️ File not found: {} (looked in {})", storageKey, filePath);
                throw new IOException("File not found: " + storageKey);
            }

            log.info("📁 Loading file from local filesystem: {} from {}", storageKey, filePath);
            return new FileSystemResource(filePath);

        } catch (IOException e) {
            log.error("❌ Failed to load file: {}", e.getMessage(), e);
            throw e;
        }
    }

    @Override
    public void delete(String storageKey) throws IOException {
        try {
            Path storagePath = Paths.get(storageRoot).toAbsolutePath().normalize();
            Path filePath = storagePath.resolve(storageKey).normalize();
            
            if (!filePath.startsWith(storagePath)) {
                throw new SecurityException("Path traversal attempt detected.");
            }

            if (!Files.exists(filePath)) {
                log.warn("⚠️ File not found for deletion: {}", storageKey);
                return;
            }

            Files.delete(filePath);
            log.info("✅ File deleted successfully: {}", storageKey);

        } catch (IOException e) {
            log.error("❌ Failed to delete file: {}", e.getMessage(), e);
            throw e;
        }
    }

    @Override
    public boolean exists(String storageKey) {
        try {
            Path filePath = resolvePath(storageKey);
            return Files.exists(filePath);
        } catch (Exception e) {
            log.error("❌ Error checking file existence: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public long saveChunk(String tempDirKey, int chunkIndex, InputStream inputStream, long maxBytes) throws IOException {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        Path sessionDir = resolveTempSessionDir(tempDirKey);
        Files.createDirectories(sessionDir);
        Path partFile = sessionDir.resolve("chunk_" + chunkIndex + ".part").normalize();
        Path tempPartFile = sessionDir.resolve("chunk_" + chunkIndex + ".part.tmp." + UUID.randomUUID()).normalize();
        if (!partFile.startsWith(sessionDir) || !tempPartFile.startsWith(sessionDir)) {
            throw new IOException("Invalid chunk path");
        }

        long written = 0L;
        boolean completed = false;
        try {
            try (OutputStream out = Files.newOutputStream(tempPartFile)) {
                byte[] buffer = new byte[8192];
                int bytesRead;
                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    written += bytesRead;
                    if (written > maxBytes) {
                        throw new ChunkLimitExceededException(
                                "Chunk payload exceeds configured limit of " + maxBytes + " bytes");
                    }
                    out.write(buffer, 0, bytesRead);
                }
            }
            if (written == 0L) {
                throw new EmptyChunkException("Chunk payload cannot be empty");
            }
            Files.move(tempPartFile, partFile, StandardCopyOption.REPLACE_EXISTING);
            completed = true;
            return written;
        } finally {
            if (!completed) {
                Files.deleteIfExists(tempPartFile);
            }
        }
    }

    @Override
    public String assembleChunks(String tempDirKey, int totalChunks, String originalFileName) throws IOException {
        Path sessionDir = resolveTempSessionDir(tempDirKey);
        Path storagePath = Paths.get(storageRoot).toAbsolutePath().normalize();
        Files.createDirectories(storagePath);

        String uniqueKey = buildUniqueStorageKey(originalFileName);
        Path targetFile = storagePath.resolve(uniqueKey).normalize();
        if (!targetFile.startsWith(storagePath)) {
            throw new IOException("Invalid target storage key");
        }

        try (var out = Files.newOutputStream(targetFile)) {
            for (int i = 0; i < totalChunks; i++) {
                Path partFile = sessionDir.resolve("chunk_" + i + ".part").normalize();
                if (!partFile.startsWith(sessionDir) || !Files.exists(partFile)) {
                    Files.deleteIfExists(targetFile);
                    throw new IOException("Missing chunk " + i + " during assembly");
                }
                Files.copy(partFile, out);
            }
        } catch (IOException ex) {
            Files.deleteIfExists(targetFile);
            throw ex;
        }
        return uniqueKey;
    }

    @Override
    public void deleteChunkSession(String tempDirKey) throws IOException {
        if (tempDirKey == null || tempDirKey.isBlank()) {
            return;
        }
        Path sessionDir = resolveTempSessionDir(tempDirKey);
        if (!Files.exists(sessionDir)) {
            return;
        }
        try (var walk = Files.walk(sessionDir)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException e) {
                            log.warn("Failed deleting temp chunk path {}: {}", p, e.getMessage());
                        }
                    });
        }
    }

    @Override
    public String copyExisting(String sourceStorageKey, String originalFileName) throws IOException {
        Path sourcePath = resolvePath(sourceStorageKey);
        if (!Files.exists(sourcePath)) {
            throw new IOException("Source file not found: " + sourceStorageKey);
        }
        Path storagePath = Paths.get(storageRoot).toAbsolutePath().normalize();
        Files.createDirectories(storagePath);
        String targetKey = buildUniqueStorageKey(originalFileName != null ? originalFileName : sourcePath.getFileName().toString());
        Path targetPath = storagePath.resolve(targetKey).normalize();
        if (!targetPath.startsWith(storagePath)) {
            throw new IOException("Invalid cloned storage key");
        }
        Files.copy(sourcePath, targetPath);
        return targetKey;
    }

    @Override
    public Path resolvePath(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            throw new IllegalArgumentException("Storage key cannot be blank");
        }
        Path storagePath = Paths.get(storageRoot).toAbsolutePath().normalize();
        Path resolved = storagePath.resolve(storageKey).normalize();
        if (!resolved.startsWith(storagePath)) {
            throw new IllegalArgumentException("Path traversal blocked for storage key: " + storageKey);
        }
        return resolved;
    }

    private Path resolveTempSessionDir(String tempDirKey) throws IOException {
        if (tempDirKey == null || tempDirKey.isBlank()
                || tempDirKey.contains("..") || tempDirKey.contains("/") || tempDirKey.contains("\\")) {
            throw new IOException("Invalid temp session directory key");
        }
        Path tempRoot = Paths.get(storageTempRoot).toAbsolutePath().normalize();
        Path sessionDir = tempRoot.resolve(tempDirKey).normalize();
        if (!sessionDir.startsWith(tempRoot)) {
            throw new IOException("Temp session path traversal blocked");
        }
        return sessionDir;
    }

    private String buildUniqueStorageKey(String originalFileName) {
        String sanitized = (originalFileName == null ? "file" : originalFileName)
                .replaceAll("[^a-zA-Z0-9._-]", "_");
        if (sanitized.length() > 120) {
            sanitized = sanitized.substring(sanitized.length() - 120);
        }
        return UUID.randomUUID() + "_" + sanitized;
    }
}