package com.example.Media.application.service.interfaces;

import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;

/**
 * Contract for secure MIME-type magic-byte detection and cryptographic checksum calculation.
 */
public interface IMimeTypeDetector {

    String detectAndValidateMimeType(MultipartFile file);

    String calculateSha256Checksum(MultipartFile file);

    void preValidateExtensionOrMime(String originalFileName, String declaredMimeType);

    String detectAndValidateMimeType(Path filePath, String originalFileName);

    String calculateSha256Checksum(Path filePath);
}
