package com.example.Billing.infrastructure.event;

import com.example.Billing.application.service.interfaces.IBillingSettingsInitializer;
import com.example.Billing.infrastructure.client.NotificationServiceClient;
import com.example.Billing.infrastructure.persistence.document.UserBillingSettingsDocument;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentFailedEventListener {

    private final IBillingSettingsInitializer settingsInitializer;
    private final NotificationServiceClient notificationServiceClient;

    @Async
    @EventListener
    public void onPaymentFailed(PaymentFailedEvent event) {
        String userId = event.getUserId();
        String invoiceId = event.getInvoiceId();
        log.info("[PAYMENT EVENT] Processing PaymentFailedEvent for invoice {} | user {}", invoiceId, userId);

        UserBillingSettingsDocument settings = null;
        try {
            settings = settingsInitializer.getOrInitialize(userId);
        } catch (Exception ex) {
            log.warn("Could not load billing settings for user {} on payment failure: {}", userId, ex.getMessage());
        }

        boolean inAppEnabled = settings == null
                || Boolean.TRUE.equals(settings.getInAppAlertsEnabled())
                || Boolean.TRUE.equals(settings.getInAppDeliveryEnabled());
        if (!inAppEnabled) {
            return;
        }

        try {
            String reason = event.getFailureReason() != null && !event.getFailureReason().isBlank()
                    ? event.getFailureReason()
                    : "Payment authorization failed";
            notificationServiceClient.sendNotification(NotificationServiceClient.InternalNotificationRequest.builder()
                    .recipientUserId(userId)
                    .type("PAYMENT_FAILED")
                    .payload(NotificationServiceClient.NotificationPayloadDTO.builder()
                            .invoiceId(invoiceId)
                            .message(String.format("Payment failed for invoice %s: %s", invoiceId, reason))
                            .actionUrl("/billing")
                            .build())
                    .build());
        } catch (Exception ex) {
            log.warn("Failed sending PAYMENT_FAILED notification for {}: {}", invoiceId, ex.getMessage());
        }
    }
}
