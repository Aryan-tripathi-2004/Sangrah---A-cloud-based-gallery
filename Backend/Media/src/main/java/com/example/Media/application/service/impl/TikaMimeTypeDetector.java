package com.example.Media.application.service.impl;

import com.example.Media.application.service.interfaces.IMimeTypeDetector;
import com.example.Media.shared.exception.DomainValidationException;
import com.example.Media.shared.exception.MediaProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Apache Tika-backed content sniffer ensuring streams are deterministically closed
 * and all legitimate image and video formats (including HEIC, AVIF, MKV, MOV, RAW) are accepted.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TikaMimeTypeDetector implements IMimeTypeDetector {

    private static final Set<String> EXTRA_ALLOWED_CONTAINER_MIMES = Set.of(
            "application/mp4",
            "application/mxf"
    );

    private static final Map<String, String> EXTENSION_TO_MIME_FALLBACK = Map.ofEntries(
            Map.entry(".heic", "image/heic"),
            Map.entry(".heif", "image/heif"),
            Map.entry(".avif", "image/avif"),
            Map.entry(".webp", "image/webp"),
            Map.entry(".jpg", "image/jpeg"),
            Map.entry(".jpeg", "image/jpeg"),
            Map.entry(".png", "image/png"),
            Map.entry(".gif", "image/gif"),
            Map.entry(".bmp", "image/bmp"),
            Map.entry(".tif", "image/tiff"),
            Map.entry(".tiff", "image/tiff"),
            Map.entry(".svg", "image/svg+xml"),
            Map.entry(".dng", "image/x-adobe-dng"),
            Map.entry(".cr2", "image/x-canon-cr2"),
            Map.entry(".nef", "image/x-nikon-nef"),
            Map.entry(".arw", "image/x-sony-arw"),
            Map.entry(".mp4", "video/mp4"),
            Map.entry(".m4v", "video/x-m4v"),
            Map.entry(".mov", "video/quicktime"),
            Map.entry(".mkv", "video/x-matroska"),
            Map.entry(".webm", "video/webm"),
            Map.entry(".avi", "video/x-msvideo"),
            Map.entry(".wmv", "video/x-ms-wmv"),
            Map.entry(".flv", "video/x-flv"),
            Map.entry(".mpeg", "video/mpeg"),
            Map.entry(".mpg", "video/mpeg"),
            Map.entry(".3gp", "video/3gpp"),
            Map.entry(".3g2", "video/3gpp2"),
            Map.entry(".ogv", "video/ogg"),
            Map.entry(".ts", "video/mp2t"),
            Map.entry(".mts", "video/mp2t")
    );

    private static final Set<String> BLOCKED_ACTIVE_EXTENSIONS = Set.of(
            ".html", ".htm", ".js", ".mjs", ".exe", ".bat", ".cmd", ".sh", ".ps1", ".php", ".jsp"
    );

    private final Tika tika;

    @Override
    public String detectAndValidateMimeType(MultipartFile file) {
        String originalFilename = file.getOriginalFilename();
        try (InputStream is = file.getInputStream()) {
            return detectAndNormalizeMime(is, originalFilename);
        } catch (IOException e) {
            log.error("Failed to detect MIME type for file {}: {}", originalFilename, e.getMessage());
            throw new DomainValidationException("Unable to determine MIME type", e);
        }
    }

    @Override
    public void preValidateExtensionOrMime(String originalFileName, String declaredMimeType) {
        String ext = extractExtension(originalFileName);
        if (!ext.isEmpty() && BLOCKED_ACTIVE_EXTENSIONS.contains(ext)) {
            throw new DomainValidationException("File extension not allowed: " + ext);
        }
        String normalizedMime = declaredMimeType != null ? declaredMimeType.trim().toLowerCase(Locale.ROOT) : "";
        boolean hasKnownMediaExt = !ext.isEmpty() && EXTENSION_TO_MIME_FALLBACK.containsKey(ext);
        boolean hasMediaMime = normalizedMime.startsWith("image/")
                || normalizedMime.startsWith("video/")
                || EXTRA_ALLOWED_CONTAINER_MIMES.contains(normalizedMime);

        if (!normalizedMime.isEmpty() && !hasMediaMime && !"application/octet-stream".equals(normalizedMime)) {
            throw new DomainValidationException("Unsupported media MIME type: " + declaredMimeType);
        }
        if (normalizedMime.isEmpty() && !hasKnownMediaExt) {
            throw new DomainValidationException("Unsupported or unknown image/video file extension: " + originalFileName);
        }
    }

    @Override
    public String detectAndValidateMimeType(Path filePath, String originalFileName) {
        try (InputStream is = new BufferedInputStream(Files.newInputStream(filePath))) {
            return detectAndNormalizeMime(is, originalFileName);
        } catch (IOException e) {
            log.error("Failed to detect MIME type from path {} ({}): {}", filePath, originalFileName, e.getMessage());
            throw new DomainValidationException("Unable to determine MIME type", e);
        }
    }

    @Override
    public String calculateSha256Checksum(MultipartFile file) {
        try (InputStream is = file.getInputStream()) {
            return computeSha256(is);
        } catch (IOException e) {
            log.error("Failed to calculate SHA-256 checksum: {}", e.getMessage());
            throw new MediaProcessingException("Failed to calculate checksum", e);
        }
    }

    @Override
    public String calculateSha256Checksum(Path filePath) {
        try (InputStream is = new BufferedInputStream(Files.newInputStream(filePath))) {
            return computeSha256(is);
        } catch (IOException e) {
            log.error("Failed to calculate SHA-256 checksum for path {}: {}", filePath, e.getMessage());
            throw new MediaProcessingException("Failed to calculate checksum", e);
        }
    }

    private String detectAndNormalizeMime(InputStream is, String originalFilename) throws IOException {
        String ext = extractExtension(originalFilename);
        if (!ext.isEmpty() && BLOCKED_ACTIVE_EXTENSIONS.contains(ext)) {
            throw new DomainValidationException("File extension not allowed: " + ext);
        }

        String detectedMime = tika.detect(is, originalFilename);
        String normalized = detectedMime != null ? detectedMime.trim().toLowerCase(Locale.ROOT) : "";

        if ("video/quicktime".equals(normalized) && ".mp4".equals(ext)) {
            normalized = "video/mp4";
        } else if ("application/x-matroska".equals(normalized) || (normalized.isEmpty() && ".mkv".equals(ext))) {
            normalized = "video/x-matroska";
        } else if (("application/octet-stream".equals(normalized) || "application/mp4".equals(normalized)
                || "application/quicktime".equals(normalized) || "image/tiff".equals(normalized))
                && EXTENSION_TO_MIME_FALLBACK.containsKey(ext)) {
            if (!"image/tiff".equals(normalized) || (!".tif".equals(ext) && !".tiff".equals(ext))) {
                String mapped = EXTENSION_TO_MIME_FALLBACK.get(ext);
                if (mapped.startsWith("image/") || mapped.startsWith("video/")) {
                    normalized = mapped;
                }
            }
        }

        if (!(normalized.startsWith("image/") || normalized.startsWith("video/"))) {
            log.warn("Rejected unsupported MIME type '{}' for file {}", normalized, originalFilename);
            throw new DomainValidationException("Unsupported MIME type: " + detectedMime
                    + ". Only image and video files are permitted.");
        }
        return normalized;
    }

    private String computeSha256(InputStream is) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            int bytesRead;
            while ((bytesRead = is.read(buffer)) != -1) {
                digest.update(buffer, 0, bytesRead);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    private String extractExtension(String filename) {
        if (filename == null) {
            return "";
        }
        int idx = filename.lastIndexOf('.');
        if (idx < 0 || idx == filename.length() - 1) {
            return "";
        }
        return filename.substring(idx).toLowerCase(Locale.ROOT);
    }
}
