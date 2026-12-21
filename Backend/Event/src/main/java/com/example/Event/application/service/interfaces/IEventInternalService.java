package com.example.Event.application.service.interfaces;

import com.example.Event.api.dto.request.EventMediaRestoreRequest;
import com.example.Event.api.dto.response.EventInternalDTO;
import com.example.Event.api.dto.response.EventInternalDetailResponse;
import org.springframework.data.domain.Page;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Internal query and media-restoration contract for Event coordination.
 */
public interface IEventInternalService {
    EventInternalDTO getEventById(String eventId);
    EventInternalDetailResponse getEventInternalDetail(String eventId);
    Page<EventInternalDetailResponse> getUserEventsInternal(String userId, Integer page, Integer size);
    Map<String, String> resolveEventIdsByMediaIds(Collection<String> mediaIds);
    List<EventInternalDTO> getEventsByOwner(String ownerUserId);
    List<EventInternalDTO> getPublicEvents();
    List<EventInternalDTO> getProtectedEvents();
    void restoreEventMedia(String mediaId, EventMediaRestoreRequest request);
}