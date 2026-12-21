package com.example.Billing.infrastructure.event;

import com.example.Billing.application.service.interfaces.IBillingSettingsInitializer;
import com.example.Billing.application.service.interfaces.IInvoiceLifecycleService;
import com.example.Billing.infrastructure.client.NotificationServiceClient;
import com.example.Billing.infrastructure.persistence.document.UserBillingSettingsDocument;
import com.example.Billing.shared.util.BillingCalculator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Slf4j
@Component
@RequiredArgsConstructor
public class InvoicePaidEventListener {

    private final IInvoiceLifecycleService invoiceLifecycleService;
    private final IBillingSettingsInitializer settingsInitializer;
    private final NotificationServiceClient notificationServiceClient;
    private final BillingCalculator calculator;

    @Async
    @EventListener
    public void onInvoicePaid(InvoicePaidEvent event) {
        log.info("[PAYMENT EVENT] Processing InvoicePaidEvent for invoice: {} | user: {}",
                event.getInvoiceId(), event.getUserId());
        invoiceLifecycleService.processPaidInvoiceReceiptAndNotification(
                event.getUserId(), event.getInvoiceId());

        try {
            UserBillingSettingsDocument settings = settingsInitializer.getOrInitialize(event.getUserId());
            if (!Boolean.TRUE.equals(settings.getInAppDeliveryEnabled())) {
                return;
            }
            String formattedAmount = calculator.formatCurrency(
                    event.getTotalAmount() != null ? event.getTotalAmount() : BigDecimal.ZERO);
            notificationServiceClient.sendNotification(NotificationServiceClient.InternalNotificationRequest.builder()
                    .recipientUserId(event.getUserId())
                    .type("PAYMENT_SUCCEEDED")
                    .payload(NotificationServiceClient.NotificationPayloadDTO.builder()
                            .invoiceId(event.getInvoiceId())
                            .amountDisplay(formattedAmount)
                            .amountFormatted(formattedAmount)
                            .message(String.format("Payment received for invoice %s (%s).",
                                    event.getInvoiceId(), formattedAmount))
                            .actionUrl("/billing")
                            .build())
                    .build());
        } catch (Exception ex) {
            log.warn("Failed sending PAYMENT_SUCCEEDED in-app notification for {}: {}",
                    event.getInvoiceId(), ex.getMessage());
        }
    }
}
