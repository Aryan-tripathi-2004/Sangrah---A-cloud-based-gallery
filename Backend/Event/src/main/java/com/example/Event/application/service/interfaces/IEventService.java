package com.example.Event.application.service.interfaces;

import com.example.Event.api.dto.request.EventRequest;
import com.example.Event.api.dto.request.EventSettingsRequest;
import com.example.Event.api.dto.request.EventUpdateRequest;
import com.example.Event.api.dto.response.EventActivityLogResponse;
import com.example.Event.api.dto.response.EventCreateResponse;
import com.example.Event.api.dto.response.EventDeleteResponse;
import com.example.Event.api.dto.response.EventResponse;
import com.example.Event.api.dto.response.EventSettingsResponse;
import com.example.Event.api.dto.response.EventSummaryResponse;
import com.example.Event.api.dto.response.EventUpdateResponse;
import com.example.Event.shared.enums.EventScope;
import com.example.Event.shared.enums.EventVisibility;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface IEventService {
    EventCreateResponse createEvent(EventRequest request, MultipartFile coverMedia, String userId);

    default EventCreateResponse createEvent(EventRequest request, String userId) {
        return createEvent(request, null, userId);
    }

    List<EventSummaryResponse> getGlobalEvents(String userId);

    List<EventSummaryResponse> getMyEvents(String userId);

    EventResponse getEvent(String eventId, String userId);

    EventResponse updateEvent(
            String eventId,
            EventUpdateRequest eventDetails,
            MultipartFile coverMedia,
            String userId);

    EventDeleteResponse deleteEvent(String eventId, String userId);

    EventResponse restoreEvent(String eventId, String userId);

    EventDeleteResponse permanentlyDeleteEvent(String eventId, String userId);

    EventSettingsResponse getSettings(String eventId, String userId);

    EventSettingsResponse updateSettings(String eventId, EventSettingsRequest request, String userId);

    List<EventSummaryResponse> getEventsWithPendingRequests(String userId);

    List<EventSummaryResponse> getCollaboratingEvents(String userId);

    List<EventSummaryResponse> getDeletedEvents(String userId);

    Page<EventSummaryResponse> getPublicProfileEvents(String targetUserId, Pageable pageable);

    Page<EventSummaryResponse> getPublicProfileEvents(String targetUserId, Integer page, Integer size);

    default List<EventSummaryResponse> getPublicProfileEvents(String targetUserId) {
        return getPublicProfileEvents(targetUserId, 0, 20).getContent();
    }

    Page<EventActivityLogResponse> getEventActivity(String eventId, String userId, Integer page, Integer size);

    default List<EventActivityLogResponse> getEventActivity(String eventId, String userId) {
        return getEventActivity(eventId, userId, 0, null).getContent();
    }

    default List<EventSummaryResponse> getEvents(String userId, EventScope scope) {
        EventScope targetScope = scope != null ? scope : EventScope.GLOBAL;
        return switch (targetScope) {
            case MY_EVENTS -> getMyEvents(userId);
            case PENDING_REQUESTS -> getEventsWithPendingRequests(userId);
            case COLLABORATING -> getCollaboratingEvents(userId);
            case DELETED -> getDeletedEvents(userId);
            default -> getGlobalEvents(userId);
        };
    }

    Page<EventSummaryResponse> getGlobalEvents(String userId, Pageable pageable);

    Page<EventSummaryResponse> getGlobalEvents(String userId, EventVisibility visibility, Pageable pageable);

    Page<EventSummaryResponse> getMyEvents(String userId, Pageable pageable);

    Page<EventSummaryResponse> getEventsWithPendingRequests(String userId, Pageable pageable);

    Page<EventSummaryResponse> getEvents(
            String userId, EventScope scope, EventVisibility visibility,
            String accessStatus, String search, String sort, Pageable pageable);

    Page<EventSummaryResponse> getEvents(
            String userId, EventScope scope, EventVisibility visibility,
            String accessStatus, String search, String sort, Integer page, Integer size);

    default Page<EventSummaryResponse> getEvents(String userId, EventScope scope, Pageable pageable) {
        return getEvents(userId, scope, null, null, null, null, pageable);
    }

    default Page<EventSummaryResponse> getEvents(String userId, EventScope scope, EventVisibility visibility, Pageable pageable) {
        return getEvents(userId, scope, visibility, null, null, null, pageable);
    }
}
