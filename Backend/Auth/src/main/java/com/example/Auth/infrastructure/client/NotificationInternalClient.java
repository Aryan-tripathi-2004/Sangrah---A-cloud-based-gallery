package com.example.Auth.infrastructure.client;

import com.example.Auth.infrastructure.client.dto.InternalNotificationRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "notification-internal-auth", url = "${notification.service.url}")
public interface NotificationInternalClient {

    @PostMapping("/internal/api/v1/notifications")
    void createNotification(@RequestBody InternalNotificationRequest body);

    @DeleteMapping("/internal/api/v1/notifications/user/{userId}")
    void deleteUserNotifications(@PathVariable("userId") String userId);
}
