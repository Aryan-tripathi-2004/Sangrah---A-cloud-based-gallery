package com.example.Notification.application.service.impl;

import com.example.Notification.api.dto.request.InternalNotificationRequest;
import com.example.Notification.api.dto.request.NotificationStatusUpdateRequest;
import com.example.Notification.api.dto.response.BulkActionResponse;
import com.example.Notification.api.dto.response.HealthResponse;
import com.example.Notification.api.dto.response.NotificationActionResponse;
import com.example.Notification.api.dto.response.NotificationCountsResponse;
import com.example.Notification.api.dto.response.NotificationListResponse;
import com.example.Notification.api.dto.response.NotificationPreferenceResponse;
import com.example.Notification.api.dto.response.NotificationResponse;
import com.example.Notification.application.service.interfaces.INotificationService;
import com.example.Notification.infrastructure.mapper.NotificationMapper;
import com.example.Notification.infrastructure.persistence.document.NotificationDocument;
import com.example.Notification.infrastructure.persistence.document.NotificationPreferenceDocument;
import com.example.Notification.infrastructure.persistence.repository.NotificationPreferenceRepository;
import com.example.Notification.infrastructure.persistence.repository.NotificationRepository;
import com.example.Notification.shared.enums.NotificationCategory;
import com.example.Notification.shared.exception.PermissionDeniedException;
import com.example.Notification.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationServiceImpl implements INotificationService {

    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final NotificationMapper notificationMapper;

    @Value("${notification.pagination.default-skip}")
    private int defaultSkip;

    @Value("${notification.pagination.default-limit}")
    private int defaultLimit;

    @Value("${notification.pagination.min-skip}")
    private int minSkip;

    @Value("${notification.pagination.min-limit}")
    private int minLimit;

    @Value("${notification.pagination.max-limit}")
    private int maxLimit;

    @Value("${notification.preference.default-in-app-enabled}")
    private boolean defaultInAppEnabled;

    @Value("${notification.preference.default-email-enabled}")
    private boolean defaultEmailEnabled;

    @Override
    @Transactional
    public NotificationActionResponse createNotification(InternalNotificationRequest request) {
        log.info("[Notification Service] Creating notification - Type: {}, Recipient: {}", request.type(), request.recipientUserId());

        NotificationPreferenceResponse preferences = getPreferences(request.recipientUserId());
        if (!preferences.inAppEnabled()) {
            log.info("[Notification Service] Skipping in-app notification for user {} per preference", request.recipientUserId());
            return new NotificationActionResponse(
                    null,
                    false,
                    "In-app notifications disabled by user preference"
            );
        }

        NotificationDocument notification = notificationMapper.toDocument(request);
        if (notification.getCategory() == null) {
            notification.setCategory(NotificationCategory.resolve(request.type(), notification.getPayload()));
        }
        NotificationDocument saved = notificationRepository.save(notification);
        log.info("[Notification Service] Notification created successfully - ID: {}, Type: {}", saved.getId(), request.type());

        return new NotificationActionResponse(
                saved.getId(),
                saved.isRead(),
                "Notification created successfully"
        );
    }

    @Override
    public NotificationListResponse getUserNotifications(String userId, int skip, int limit) {
        int validLimit = Math.min(maxLimit, Math.max(minLimit, limit));
        int validSkip = Math.max(minSkip, skip);
        int page = validSkip / validLimit;
        return getUserNotificationsPaged(userId, null, page, validLimit);
    }

    @Override
    public NotificationListResponse getUserNotifications(String userId, Integer page, Integer size, Integer skip, Integer limit) {
        return getUserNotifications(userId, null, page, size, skip, limit);
    }

    @Override
    public NotificationListResponse getUserNotifications(
            String userId,
            NotificationCategory category,
            Integer page,
            Integer size,
            Integer skip,
            Integer limit) {
        int calculatedPage = 0;
        int calculatedSize = defaultLimit;

        if (page != null || size != null) {
            calculatedPage = page != null ? Math.max(0, page) : 0;
            calculatedSize = size != null ? Math.min(maxLimit, Math.max(minLimit, size)) : defaultLimit;
        } else if (skip != null || limit != null) {
            int lim = limit != null ? Math.min(maxLimit, Math.max(minLimit, limit)) : defaultLimit;
            int sk = skip != null ? Math.max(minSkip, skip) : defaultSkip;
            calculatedPage = sk / lim;
            calculatedSize = lim;
        }
        return getUserNotificationsPaged(userId, category, calculatedPage, calculatedSize);
    }

    @Override
    public NotificationListResponse getUserNotificationsPaged(String userId, int page, int size) {
        return getUserNotificationsPaged(userId, null, page, size);
    }

    @Override
    public NotificationListResponse getUserNotificationsPaged(String userId, NotificationCategory category, int page, int size) {
        int validPage = Math.max(0, page);
        int validSize = Math.min(maxLimit, Math.max(minLimit, size));
        log.info("[Notification Service] Fetching paged notifications for user: {} | category: {} | Page: {}, Size: {}",
                userId, category, validPage, validSize);

        Pageable pageable = PageRequest.of(validPage, validSize);
        Page<NotificationDocument> paginated = category == null
                ? notificationRepository.findByRecipientUserIdOrderByCreatedAtDesc(userId, pageable)
                : notificationRepository.findByRecipientUserIdAndCategoryOrderByCreatedAtDesc(userId, category, pageable);

        List<NotificationResponse> dtos = paginated.getContent().stream()
                .map(notificationMapper::toResponse)
                .collect(Collectors.toList());

        long unreadCount = category == null
                ? getUnreadCount(userId)
                : notificationRepository.countByRecipientUserIdAndCategoryAndReadFalse(userId, category);
        long totalCount = paginated.getTotalElements();

        log.info("[Notification Service] Retrieved {} notifications for user: {}", dtos.size(), userId);

        return new NotificationListResponse(
                dtos,
                unreadCount,
                totalCount,
                validPage * validSize,
                validSize,
                validPage,
                validSize,
                paginated.getTotalPages(),
                paginated.hasNext()
        );
    }

    @Override
    public NotificationCountsResponse getNotificationCounts(String userId) {
        long totalCount = notificationRepository.countByRecipientUserId(userId);
        long unreadCount = notificationRepository.countByRecipientUserIdAndReadFalse(userId);
        Map<String, Long> categoryTotalCounts = new LinkedHashMap<>();
        Map<String, Long> categoryUnreadCounts = new LinkedHashMap<>();
        for (NotificationCategory category : NotificationCategory.values()) {
            categoryTotalCounts.put(
                    category.name(),
                    notificationRepository.countByRecipientUserIdAndCategory(userId, category)
            );
            categoryUnreadCounts.put(
                    category.name(),
                    notificationRepository.countByRecipientUserIdAndCategoryAndReadFalse(userId, category)
            );
        }
        return new NotificationCountsResponse(totalCount, unreadCount, categoryTotalCounts, categoryUnreadCounts);
    }

    @Override
    public List<NotificationResponse> getUnreadNotifications(String userId) {
        log.info("[Notification Service] Fetching unread notifications for user: {}", userId);
        List<NotificationDocument> unread = notificationRepository.findByRecipientUserIdAndReadFalse(userId);
        log.info("[Notification Service] Found {} unread notifications for user: {}", unread.size(), userId);
        return unread.stream()
                .map(notificationMapper::toResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public NotificationActionResponse markAsRead(String userId, String notificationId) {
        log.info("[Notification Service] Marking notification as read - ID: {}", notificationId);

        NotificationDocument notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> {
                    log.warn("[Notification Service] Notification not found - ID: {}", notificationId);
                    return new ResourceNotFoundException("Notification not found with ID: " + notificationId);
                });

        if (!notification.getRecipientUserId().equals(userId)) {
            log.warn("[Notification Service] User {} tried to read notification of user {}", userId, notification.getRecipientUserId());
            throw new PermissionDeniedException("Permission denied");
        }

        notification.setRead(true);
        notification.setReadAt(Instant.now());
        NotificationDocument updated = notificationRepository.save(notification);
        log.info("[Notification Service] Notification marked as read - ID: {}", notificationId);

        return new NotificationActionResponse(
                updated.getId(),
                updated.isRead(),
                "Notification marked as read"
        );
    }

    @Override
    public BulkActionResponse markAllAsRead(String userId) {
        log.info("[Notification Service] Marking all notifications as read for user: {}", userId);

        long count = notificationRepository.markAllAsReadByUserId(userId, Instant.now());

        log.info("[Notification Service] Marked {} notifications as read for user: {}", count, userId);
        return new BulkActionResponse(
                count,
                "All notifications marked as read"
        );
    }

    @Override
    @Transactional
    public BulkActionResponse updateNotificationStatus(String userId, NotificationStatusUpdateRequest request) {
        log.info("[Notification Service] Bulk updating notification status for user: {}", userId);

        if (request.notificationIds() == null || request.notificationIds().isEmpty()) {
            if (request.read()) {
                return markAllAsRead(userId);
            } else {
                log.info("[Notification Service] Bulk mark as unread not supported via empty list");
                return new BulkActionResponse(0, "No notifications updated");
            }
        }

        List<NotificationDocument> notifications = notificationRepository.findAllById(request.notificationIds());
        Instant now = Instant.now();

        List<NotificationDocument> validNotifications = new ArrayList<>();
        for (NotificationDocument notification : notifications) {
            if (userId != null && userId.equals(notification.getRecipientUserId())) {
                notification.setRead(request.read());
                notification.setReadAt(request.read() ? now : null);
                validNotifications.add(notification);
            }
        }

        if (!validNotifications.isEmpty()) {
            notificationRepository.saveAll(validNotifications);
        }

        return new BulkActionResponse(validNotifications.size(), "Notifications updated");
    }

    @Override
    @Transactional
    public void deleteNotification(String userId, String notificationId) {
        log.info("[Notification Service] Deleting notification - ID: {} for user: {}", notificationId, userId);

        if (userId == null || userId.isBlank()) {
            throw new PermissionDeniedException("Authentication context is required to delete a notification");
        }

        NotificationDocument notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found with ID: " + notificationId));

        if (!userId.equals(notification.getRecipientUserId())) {
            throw new PermissionDeniedException("Permission denied: You do not own this notification");
        }

        notificationRepository.delete(notification);
        log.info("[Notification Service] Notification deleted successfully - ID: {}", notificationId);
    }

    @Override
    @Transactional
    public void purgeUserData(String userId) {
        if (userId == null || userId.isBlank()) {
            return;
        }
        long deletedNotifications = notificationRepository.deleteAllByRecipientUserId(userId);
        long deletedPreferences = preferenceRepository.deleteAllByUserId(userId);
        log.info("[Notification Service] Purged {} notifications and {} preferences for user {}",
                deletedNotifications, deletedPreferences, userId);
    }

    @Override
    public long getTotalCount(String userId) {
        log.info("[Notification Service] Getting total notification count for user: {}", userId);
        long count = notificationRepository.countByRecipientUserId(userId);
        log.info("[Notification Service] Total notification count for user {}: {}", userId, count);
        return count;
    }

    @Override
    public long getUnreadCount(String userId) {
        log.info("[Notification Service] Getting unread notification count for user: {}", userId);
        long count = notificationRepository.countByRecipientUserIdAndReadFalse(userId);
        log.info("[Notification Service] Unread notification count for user {}: {}", userId, count);
        return count;
    }

    @Override
    public NotificationPreferenceResponse getPreferences(String userId) {
        return preferenceRepository.findByUserId(userId)
                .map(pref -> new NotificationPreferenceResponse(pref.isInAppEnabled(), pref.isEmailEnabled()))
                .orElseGet(() -> new NotificationPreferenceResponse(defaultInAppEnabled, defaultEmailEnabled));
    }

    @Override
    public NotificationPreferenceResponse updatePreferences(String userId, Boolean inAppEnabled, Boolean emailEnabled) {
        NotificationPreferenceDocument preference = preferenceRepository.findByUserId(userId)
                .orElseGet(() -> NotificationPreferenceDocument.builder()
                        .userId(userId)
                        .inAppEnabled(defaultInAppEnabled)
                        .emailEnabled(defaultEmailEnabled)
                        .build());

        if (inAppEnabled != null) {
            preference.setInAppEnabled(inAppEnabled);
        }
        if (emailEnabled != null) {
            preference.setEmailEnabled(emailEnabled);
        }
        preference.setUpdatedAt(Instant.now());

        NotificationPreferenceDocument saved = preferenceRepository.save(preference);
        return new NotificationPreferenceResponse(saved.isInAppEnabled(), saved.isEmailEnabled());
    }

    @Override
    public HealthResponse getHealth() {
        log.info("[Notification Service] Health check requested");
        return new HealthResponse(
                "UP",
                "Notification Service",
                System.currentTimeMillis()
        );
    }
}
