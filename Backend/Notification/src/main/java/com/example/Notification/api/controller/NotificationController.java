package com.example.Notification.api.controller;

import com.example.Notification.api.annotation.CurrentUserId;
import com.example.Notification.api.dto.request.NotificationStatusUpdateRequest;
import com.example.Notification.api.dto.response.BulkActionResponse;
import com.example.Notification.api.dto.response.HealthResponse;
import com.example.Notification.api.dto.response.NotificationCountsResponse;
import com.example.Notification.api.dto.response.NotificationListResponse;
import com.example.Notification.api.dto.response.UnreadCountResponse;
import com.example.Notification.application.service.interfaces.INotificationService;
import com.example.Notification.shared.enums.NotificationCategory;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final INotificationService notificationService;

    @GetMapping
    @Operation(summary = "Get user's notifications")
    public ResponseEntity<NotificationListResponse> list(
            @CurrentUserId String userId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) Integer skip,
            @RequestParam(required = false) Integer limit) {
        NotificationCategory parsedCategory = null;
        if (category != null && !category.isBlank()) {
            parsedCategory = NotificationCategory.fromString(category);
            if (parsedCategory == null) {
                throw new IllegalArgumentException("Unsupported notification category: " + category);
            }
        }
        return ResponseEntity.ok(notificationService.getUserNotifications(userId, parsedCategory, page, size, skip, limit));
    }

    @GetMapping("/counts")
    @Operation(summary = "Get notification total and unread counts grouped by category")
    public ResponseEntity<NotificationCountsResponse> getCounts(@CurrentUserId String userId) {
        return ResponseEntity.ok(notificationService.getNotificationCounts(userId));
    }

    @GetMapping("/unread-count")
    @Operation(summary = "Get user's unread notification count")
    public ResponseEntity<UnreadCountResponse> getUnreadCount(@CurrentUserId String userId) {
        return ResponseEntity.ok(new UnreadCountResponse(notificationService.getUnreadCount(userId)));
    }

    @PatchMapping("/status")
    @Operation(summary = "Update notification read status", description = "Provide specific IDs to update, or leave empty to update all")
    public ResponseEntity<BulkActionResponse> updateNotificationStatus(
            @CurrentUserId String userId,
            @Valid @RequestBody NotificationStatusUpdateRequest request) {
        return ResponseEntity.ok(notificationService.updateNotificationStatus(userId, request));
    }

    @DeleteMapping("/{notificationId}")
    @Operation(summary = "Delete notification")
    public ResponseEntity<Void> deleteNotification(
            @CurrentUserId String userId,
            @PathVariable String notificationId) {
        notificationService.deleteNotification(userId, notificationId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/health")
    @Operation(summary = "Health check")
    public ResponseEntity<HealthResponse> health() {
        return ResponseEntity.ok(notificationService.getHealth());
    }
}
