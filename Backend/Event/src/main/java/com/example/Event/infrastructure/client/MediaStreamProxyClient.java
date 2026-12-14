package com.example.Event.infrastructure.client;

import com.example.Event.shared.exception.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Zero-heap proxy streaming event media bytes directly from MediaService with HTTP 206 Range forwarding.
 */
@Component
public class MediaStreamProxyClient {

    private static final String[] FORWARDED_HEADERS = {
            HttpHeaders.CONTENT_TYPE,
            HttpHeaders.CONTENT_RANGE,
            HttpHeaders.CONTENT_LENGTH,
            HttpHeaders.ACCEPT_RANGES,
            HttpHeaders.CONTENT_DISPOSITION,
            "X-Content-Type-Options"
    };

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Value("${media.service.url:http://localhost:8087}")
    private String mediaServiceUrl;

    @Value("${internal.service.header:X-Internal-Service-Token}")
    private String internalTokenHeader;

    @Value("${internal.service.secret:}")
    private String internalServiceSecret;

    public ResponseEntity<Resource> streamFromMediaService(
            String mediaId, String ownerUserId, String rangeHeader, Boolean raw) {
        HttpResponse<InputStream> upstream = sendStreamRequest(mediaId, ownerUserId, rangeHeader, raw);
        int status = upstream.statusCode();
        InputStream stream = upstream.body();

        try {
            ResponseEntity.BodyBuilder builder = ResponseEntity.status(status);
            for (String headerName : FORWARDED_HEADERS) {
                upstream.headers().allValues(headerName).forEach(v -> builder.header(headerName, v));
            }
            long upstreamLength = upstream.headers().firstValueAsLong(HttpHeaders.CONTENT_LENGTH).orElse(-1L);
            return builder.body(new ProxiedStreamResource(stream, upstreamLength, mediaId));
        } catch (RuntimeException ex) {
            closeQuietly(stream);
            throw ex;
        }
    }

    /**
     * Opens a raw binary stream from MediaService suitable for writing directly into a ZIP archive.
     */
    public InputStream openStreamForZip(String mediaId, String ownerUserId) {
        return sendStreamRequest(mediaId, ownerUserId, null, true).body();
    }

    private HttpResponse<InputStream> sendStreamRequest(
            String mediaId, String ownerUserId, String rangeHeader, Boolean raw) {
        String encodedId = URLEncoder.encode(mediaId, StandardCharsets.UTF_8);
        String baseUrl = mediaServiceUrl.endsWith("/")
                ? mediaServiceUrl.substring(0, mediaServiceUrl.length() - 1)
                : mediaServiceUrl;
        String targetUrl = baseUrl + "/internal/api/v1/media/" + encodedId
                + (Boolean.TRUE.equals(raw) ? "?raw=true" : "");

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(targetUrl))
                .GET()
                .header(internalTokenHeader, internalServiceSecret)
                .header(HttpHeaders.ACCEPT, "application/octet-stream");
        if (ownerUserId != null && !ownerUserId.isBlank()) {
            reqBuilder.header("X-User-Id", ownerUserId);
        }
        if (rangeHeader != null && !rangeHeader.isBlank()) {
            reqBuilder.header(HttpHeaders.RANGE, rangeHeader);
        }

        HttpResponse<InputStream> upstream;
        try {
            upstream = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while streaming event media", ex);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed contacting MediaService for streaming: " + ex.getMessage(), ex);
        }

        int status = upstream.statusCode();
        InputStream stream = upstream.body();
        if (status == 404) {
            closeQuietly(stream);
            throw new ResourceNotFoundException("Media binary not found: " + mediaId);
        }
        if (status >= 500 || (status >= 400 && status != 416)) {
            closeQuietly(stream);
            throw new IllegalStateException("MediaService returned HTTP " + status + " while streaming media " + mediaId);
        }
        return upstream;
    }

    /**
     * Streams directly via {@code ResourceHttpMessageConverter} inside {@code ResponseEntity<?>}
     * without buffering the payload into heap or hitting Spring MVC's
     * {@code StreamingResponseBody} generic return-type mismatch.
     */
    private static final class ProxiedStreamResource extends InputStreamResource {
        private final long contentLength;

        ProxiedStreamResource(InputStream inputStream, long contentLength, String mediaId) {
            super(inputStream, "Proxied event media stream for " + mediaId);
            this.contentLength = contentLength;
        }

        @Override
        public long contentLength() throws IOException {
            if (contentLength >= 0) {
                return contentLength;
            }
            throw new IOException("Content-Length unknown for chunked upstream media stream");
        }
    }

    private void closeQuietly(InputStream is) {
        if (is != null) {
            try {
                is.close();
            } catch (IOException ignored) {
            }
        }
    }
}
