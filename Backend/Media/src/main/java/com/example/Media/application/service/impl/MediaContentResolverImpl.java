package com.example.Media.application.service.impl;

import com.example.Media.application.service.interfaces.IMediaContentResolver;
import com.example.Media.application.service.interfaces.IMediaDomainClassifier;
import com.example.Media.infrastructure.mapper.MediaMapper;
import com.example.Media.infrastructure.persistence.document.MediaDocument;
import com.example.Media.infrastructure.storage.StorageProvider;
import com.example.Media.shared.exception.MediaProcessingException;
import com.example.Media.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Resolves metadata JSON responses or safe binary / HTTP 206 Partial Content byte-range streams
 * with hardened Content-Disposition and X-Content-Type-Options headers.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaContentResolverImpl implements IMediaContentResolver {

    private static final long MAX_CHUNK_BYTES = 2L * 1024L * 1024L;

    private final StorageProvider storageProvider;
    private final MediaMapper mediaMapper;
    private final IMediaDomainClassifier domainClassifier;

    @Override
    public ResponseEntity<?> buildMediaResponse(
            MediaDocument mediaDoc,
            String acceptHeader,
            String rangeHeader,
            Boolean raw) {
        boolean forceStream = Boolean.TRUE.equals(raw);
        if (!forceStream && !shouldStreamBinary(acceptHeader)) {
            return ResponseEntity.ok(mediaMapper.toResponse(mediaDoc));
        }

        if (mediaDoc.isPermanentlyDeleted() || mediaDoc.getStorageKey() == null) {
            throw new ResourceNotFoundException("Media has been permanently deleted: " + mediaDoc.getId());
        }

        Resource resource;
        try {
            resource = storageProvider.load(mediaDoc.getStorageKey());
        } catch (IOException e) {
            log.error("Failed to load file binary for storageKey {}: {}", mediaDoc.getStorageKey(), e.getMessage());
            throw new MediaProcessingException("Failed to load media file", e);
        }

        MediaType mediaType = resolveMediaType(mediaDoc);
        String safeFileName = domainClassifier.sanitizeFileName(mediaDoc.getOriginalFileName());
        boolean isSvg = "image/svg+xml".equalsIgnoreCase(mediaDoc.getMimeType());
        ContentDisposition contentDisposition = (isSvg ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(safeFileName, StandardCharsets.UTF_8)
                .build();

        long contentLength = resolveContentLength(resource);

        if (rangeHeader != null && !rangeHeader.isBlank() && contentLength > 0) {
            return buildRangeResponse(resource, contentLength, rangeHeader, mediaType, contentDisposition);
        }

        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition.toString())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header("X-Content-Type-Options", "nosniff")
                .contentType(mediaType);
        if (contentLength >= 0) {
            builder.contentLength(contentLength);
        }
        return builder.body(resource);
    }

    @Override
    public boolean shouldStreamBinary(String acceptHeader) {
        if (acceptHeader == null || acceptHeader.isBlank()) {
            return true;
        }
        return !(acceptHeader.contains("application/json")
                && !acceptHeader.contains("image/")
                && !acceptHeader.contains("video/")
                && !acceptHeader.contains("audio/"));
    }

    private ResponseEntity<?> buildRangeResponse(
            Resource resource,
            long contentLength,
            String rangeHeader,
            MediaType mediaType,
            ContentDisposition contentDisposition) {
        try {
            List<HttpRange> ranges = HttpRange.parseRanges(rangeHeader);
            if (ranges.isEmpty()) {
                return rangeNotSatisfiable(contentLength);
            }
            HttpRange range = ranges.get(0);
            long start = range.getRangeStart(contentLength);
            long end = range.getRangeEnd(contentLength);
            if (start >= contentLength || start > end) {
                return rangeNotSatisfiable(contentLength);
            }
            long rangeLength = Math.min(MAX_CHUNK_BYTES, end - start + 1);
            ResourceRegion region = new ResourceRegion(resource, start, rangeLength);
            return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                    .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition.toString())
                    .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                    .header("X-Content-Type-Options", "nosniff")
                    .contentType(mediaType)
                    .body(region);
        } catch (IllegalArgumentException ex) {
            log.warn("Invalid Range header '{}': {}", rangeHeader, ex.getMessage());
            return rangeNotSatisfiable(contentLength);
        }
    }

    private ResponseEntity<Void> rangeNotSatisfiable(long contentLength) {
        return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                .header(HttpHeaders.CONTENT_RANGE, "bytes */" + contentLength)
                .build();
    }

    private MediaType resolveMediaType(MediaDocument doc) {
        try {
            String mime = doc.getMimeType();
            String orig = doc.getOriginalFileName();
            if (("video/quicktime".equalsIgnoreCase(mime) || mime == null || mime.isBlank())
                    && orig != null && orig.toLowerCase(Locale.ROOT).endsWith(".mp4")) {
                mime = "video/mp4";
            }
            return mime != null && !mime.isBlank() ? MediaType.parseMediaType(mime) : MediaType.APPLICATION_OCTET_STREAM;
        } catch (Exception e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }

    private long resolveContentLength(Resource resource) {
        try {
            return resource.contentLength();
        } catch (IOException e) {
            return -1;
        }
    }
}
