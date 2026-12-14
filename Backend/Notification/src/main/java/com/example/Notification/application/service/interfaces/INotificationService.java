package com.example.Notification.application.service.interfaces;

import com.example.Notification.api.dto.request.InternalNotificationRequest;
import com.example.Notification.api.dto.request.NotificationStatusUpdateRequest;
import com.example.Notification.api.dto.response.BulkActionResponse;
import com.example.Notification.api.dto.response.HealthResponse;
import com.example.Notification.api.dto.response.NotificationActionResponse;
import com.example.Notification.api.dto.response.NotificationCountsResponse;
import com.example.Notification.api.dto.response.NotificationListResponse;
import com.example.Notification.api.dto.response.NotificationPreferenceResponse;
import com.example.Notification.api.dto.response.NotificationResponse;
import com.example.Notification.shared.enums.NotificationCategory;

import java.util.List;

public interface INotificationService {

    NotificationActionResponse createNotification(InternalNotificationRequest request);

    NotificationListResponse getUserNotifications(String userId, int skip, int limit);

    NotificationListResponse getUserNotifications(String userId, Integer page, Integer size, Integer skip, Integer limit);

    NotificationListResponse getUserNotifications(String userId, NotificationCategory category, Integer page, Integer size, Integer skip, Integer limit);

    NotificationListResponse getUserNotificationsPaged(String userId, int page, int size);

    NotificationListResponse getUserNotificationsPaged(String userId, NotificationCategory category, int page, int size);

    NotificationCountsResponse getNotificationCounts(String userId);

    List<NotificationResponse> getUnreadNotifications(String userId);

    NotificationActionResponse markAsRead(String userId, String notificationId);

    BulkActionResponse markAllAsRead(String userId);

    BulkActionResponse updateNotificationStatus(String userId, NotificationStatusUpdateRequest request);

    void deleteNotification(String userId, String notificationId);

    void purgeUserData(String userId);

    long getTotalCount(String userId);

    long getUnreadCount(String userId);

    NotificationPreferenceResponse getPreferences(String userId);

    NotificationPreferenceResponse updatePreferences(String userId, Boolean inAppEnabled, Boolean emailEnabled);

    HealthResponse getHealth();

}
