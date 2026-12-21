package com.example.Event.application.service.interfaces;

import com.example.Event.api.dto.request.ShareFromGalleryRequest;
import com.example.Event.api.dto.response.ShareToEventResponse;

/**
 * Segregated internal contract dedicated exclusively to sharing personal gallery
 * media into an event with idempotency and compensating cleanup.
 */
public interface IEventGalleryShareService {

    ShareToEventResponse shareFromGallery(String eventId, ShareFromGalleryRequest request);
}
