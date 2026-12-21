package com.example.Gallery.infrastructure.client;

import com.example.Gallery.api.dto.response.ShareToEventResponse;
import com.example.Gallery.infrastructure.client.dto.ShareFromGalleryInternalRequest;
import com.example.Gallery.shared.exception.DomainValidationException;
import com.example.Gallery.shared.exception.MediaProcessingException;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Facade over {@link EventServiceFeignClient} that forwards a user's existing Gallery media
 * into an Event and translates downstream errors without exposing raw service internals.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EventInternalClient {

    private static final String DEFAULT_FILE_NAME = "media";
    private static final String DEFAULT_MIME_TYPE = "application/octet-stream";

    private final EventServiceFeignClient eventServiceFeignClient;

    public ShareToEventResponse shareGalleryMediaToEvent(
            String eventId,
            String callerUserId,
            String sourceMediaId,
            String originalFileName,
            String mimeType,
            long sizeBytes) {
        ShareFromGalleryInternalRequest request = new ShareFromGalleryInternalRequest(
                sourceMediaId,
                callerUserId,
                hasText(originalFileName) ? originalFileName : DEFAULT_FILE_NAME,
                hasText(mimeType) ? mimeType : DEFAULT_MIME_TYPE,
                sizeBytes);

        try {
            return eventServiceFeignClient.shareGalleryMediaToEvent(eventId, request);
        } catch (FeignException ex) {
            int status = ex.status();
            log.warn("[Gallery -> Event] Share failed for event {} media {} (status={}): {}",
                    eventId, sourceMediaId, status, ex.getMessage());
            if (status >= 400 && status < 500) {
                throw new DomainValidationException(
                        "Unable to share media to the selected event. Please verify event access and permissions.");
            }
            throw new MediaProcessingException(
                    "Event service is currently unavailable. Please try again later.", ex);
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
