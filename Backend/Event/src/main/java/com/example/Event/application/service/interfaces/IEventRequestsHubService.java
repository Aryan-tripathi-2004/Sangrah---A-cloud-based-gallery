package com.example.Event.application.service.interfaces;

import com.example.Event.api.dto.response.RequestsHubResponses;

import java.util.List;

public interface IEventRequestsHubService {

    RequestsHubResponses.Summary getSummary(String callerUserId);

    default List<RequestsHubResponses.PendingAccessItem> getPendingAccessRequests(String callerUserId, String eventId) {
        return getPendingAccessRequests(callerUserId, eventId, 0, 100);
    }

    List<RequestsHubResponses.PendingAccessItem> getPendingAccessRequests(
            String callerUserId, String eventId, int page, int size);

    default List<RequestsHubResponses.PendingMediaUploaderGroup> getPendingMediaRequests(String callerUserId, String eventId) {
        return getPendingMediaRequests(callerUserId, eventId, 0, 100);
    }

    List<RequestsHubResponses.PendingMediaUploaderGroup> getPendingMediaRequests(
            String callerUserId, String eventId, int page, int size);

    default List<RequestsHubResponses.ProcessedItem> getProcessedRequests(String callerUserId, String kind) {
        return getProcessedRequests(callerUserId, kind, 0, 100);
    }

    List<RequestsHubResponses.ProcessedItem> getProcessedRequests(
            String callerUserId, String kind, int page, int size);
}
