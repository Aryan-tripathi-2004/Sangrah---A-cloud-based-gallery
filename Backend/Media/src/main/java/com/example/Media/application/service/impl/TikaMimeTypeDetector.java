package com.example.Media.application.service.impl;

import com.example.Media.application.service.interfaces.IMimeTypeDetector;
import com.example.Media.shared.exception.DomainValidationException;
import com.example.Media.shared.exception.MediaProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;

/**
 * Apache Tika-backed content sniffer ensuring streams are deterministically closed
 * and only allowlisted image and video formats are accepted.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TikaMimeTypeDetector implements IMimeTypeDetector {

    private static final Set<String> ALLOWED_MIME_TYPES = Set.of(
            "image/jpeg", "image/png", "image/gif", "image/webp",
            "image/heic", "image/heif", "image/bmp", "image/tiff",
            "video/mp4", "video/webm", "video/quicktime",
            "video/x-msvideo", "video/x-matroska", "video/3gpp",
            "video/3gpp2", "video/x-ms-wmv", "video/x-flv",
            "video/mpeg", "video/ogg"
    );

    private final Tika tika;

    @Override
    public String detectAndValidateMimeType(MultipartFile file) {
        String originalFilename = file.getOriginalFilename();
        String detectedMime;
        try (InputStream is = file.getInputStream()) {
            detectedMime = tika.detect(is, originalFilename);
        } catch (IOException e) {
            log.error("Failed to detect MIME type for file {}: {}", originalFilename, e.getMessage());
            throw new DomainValidationException("Unable to determine MIME type", e);
        }

        if ("video/quicktime".equalsIgnoreCase(detectedMime)
                && originalFilename != null
                && originalFilename.toLowerCase(Locale.ROOT).endsWith(".mp4")) {
            detectedMime = "video/mp4";
        }

        if (detectedMime == null || !ALLOWED_MIME_TYPES.contains(detectedMime.toLowerCase(Locale.ROOT))) {
            log.warn("Rejected unsupported MIME type '{}' for file {}", detectedMime, originalFilename);
            throw new DomainValidationException("Unsupported MIME type: " + detectedMime);
        }

        return detectedMime.toLowerCase(Locale.ROOT);
    }

    @Override
    public String calculateSha256Checksum(MultipartFile file) {
        try (InputStream is = file.getInputStream()) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = is.read(buffer)) != -1) {
                digest.update(buffer, 0, bytesRead);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException e) {
            log.error("Failed to calculate SHA-256 checksum: {}", e.getMessage());
            throw new MediaProcessingException("Failed to calculate checksum", e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }
}
