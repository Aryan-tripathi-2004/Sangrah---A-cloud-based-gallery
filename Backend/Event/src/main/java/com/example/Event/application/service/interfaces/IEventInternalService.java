package com.example.Event.application.service.interfaces;

import com.example.Event.api.dto.request.EventMediaRestoreRequest;
import com.example.Event.api.dto.response.EventInternalDTO;
import com.example.Event.api.dto.response.EventInternalDetailResponse;

import java.util.List;

public interface IEventInternalService {
    EventInternalDTO getEventById(String eventId);
    EventInternalDetailResponse getEventInternalDetail(String eventId);
    List<EventInternalDetailResponse> getUserEventsInternal(String userId);
    List<EventInternalDTO> getEventsByOwner(String ownerUserId);
    List<EventInternalDTO> getPublicEvents();
    List<EventInternalDTO> getProtectedEvents();
    void restoreEventMedia(String mediaId, EventMediaRestoreRequest request);
}