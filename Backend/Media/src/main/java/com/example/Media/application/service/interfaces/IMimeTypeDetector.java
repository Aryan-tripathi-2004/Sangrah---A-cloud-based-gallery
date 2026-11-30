package com.example.Media.application.service.interfaces;

import org.springframework.web.multipart.MultipartFile;

/**
 * Contract for secure MIME-type magic-byte detection and cryptographic checksum calculation.
 */
public interface IMimeTypeDetector {

    String detectAndValidateMimeType(MultipartFile file);

    String calculateSha256Checksum(MultipartFile file);
}
