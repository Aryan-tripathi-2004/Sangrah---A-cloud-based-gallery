package com.example.Event.application.service.interfaces;

import com.example.Event.api.dto.response.EventMediaCollectionResponse;
import com.example.Event.api.dto.response.EventMediaDetailResponse;
import org.springframework.data.domain.Pageable;

/**
 * Query-only service handling Event timeline, paginated media collections, and authorized detail lookups.
 */
public interface IEventMediaQueryService {

    EventMediaCollectionResponse getTimeline(String eventId, String userId);

    EventMediaCollectionResponse getTimeline(String eventId, String userId, Pageable pageable);

    EventMediaCollectionResponse listEventMedia(String eventId, String userId);

    EventMediaCollectionResponse listEventMedia(String eventId, String userId, Pageable pageable);

    EventMediaCollectionResponse getMediaCollection(String eventId, String userId, String view, Integer page, Integer size);

    EventMediaDetailResponse getAuthorizedMediaDetails(String eventId, String mediaId, String userId);
}
