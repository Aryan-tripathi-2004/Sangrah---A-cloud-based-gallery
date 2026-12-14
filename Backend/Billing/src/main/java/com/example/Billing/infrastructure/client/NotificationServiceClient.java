package com.example.Billing.infrastructure.client;

import lombok.Builder;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "NOTIFICATION", url = "${notification.service.url:http://localhost:8085}")
public interface NotificationServiceClient {

    @PostMapping("/internal/api/v1/notifications")
    void sendNotification(@RequestBody InternalNotificationRequest request);

    @Builder
    record InternalNotificationRequest(
            String recipientUserId,
            String type,
            NotificationPayloadDTO payload
    ) {}

    @Builder
    record NotificationPayloadDTO(
            String eventId,
            String eventTitle,
            String addedByUserEmail,
            String requesterEmail,
            String mediaTitle,
            String rejectionReason,
            String message,
            String actionUrl,
            String invoiceId,
            String amountDisplay,
            String amountFormatted
    ) {}
}
