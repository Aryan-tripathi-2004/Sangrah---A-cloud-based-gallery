package com.example.Billing.infrastructure.event;

import com.example.Billing.api.dto.response.InvoiceDTO;
import com.example.Billing.application.service.interfaces.IBillingSettingsInitializer;
import com.example.Billing.application.service.interfaces.IInvoiceLifecycleService;
import com.example.Billing.application.service.interfaces.IInvoiceNotificationService;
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
public class InvoiceCreatedEventListener {

    private final IInvoiceLifecycleService invoiceLifecycleService;
    private final IInvoiceNotificationService invoiceNotificationService;
    private final IBillingSettingsInitializer settingsInitializer;
    private final NotificationServiceClient notificationServiceClient;
    private final BillingCalculator calculator;

    @Async
    @EventListener
    public void onInvoiceCreated(InvoiceCreatedEvent event) {
        String userId = event.getUserId();
        String invoiceNumber = event.getInvoiceNumber();
        log.info("[BILLING EVENT] Processing InvoiceCreatedEvent for invoice {} | user {}", invoiceNumber, userId);

        UserBillingSettingsDocument settings = null;
        try {
            settings = settingsInitializer.getOrInitialize(userId);
        } catch (Exception ex) {
            log.warn("Could not load billing settings for user {} on invoice creation: {}", userId, ex.getMessage());
        }

        boolean emailEnabled = settings == null || Boolean.TRUE.equals(settings.getEmailDeliveryEnabled());
        boolean inAppEnabled = settings == null || Boolean.TRUE.equals(settings.getInAppDeliveryEnabled());
        BigDecimal totalAmount = event.getTotalAmount() != null ? event.getTotalAmount() : BigDecimal.ZERO;
        String formattedAmount = calculator.formatCurrency(totalAmount);

        if (emailEnabled && invoiceNumber != null) {
            try {
                InvoiceDTO dto = invoiceLifecycleService.getInvoice(userId, invoiceNumber);
                invoiceNotificationService.sendInvoiceGeneratedEmail(userId, dto);
            } catch (Exception ex) {
                log.warn("Failed sending invoice-created email for {}: {}", invoiceNumber, ex.getMessage());
            }
        }

        if (inAppEnabled) {
            try {
                notificationServiceClient.sendNotification(NotificationServiceClient.InternalNotificationRequest.builder()
                        .recipientUserId(userId)
                        .type("INVOICE_CREATED")
                        .payload(NotificationServiceClient.NotificationPayloadDTO.builder()
                                .invoiceId(invoiceNumber)
                                .amountDisplay(formattedAmount)
                                .amountFormatted(formattedAmount)
                                .message(String.format("Invoice %s is ready (%s).", invoiceNumber, formattedAmount))
                                .actionUrl("/billing")
                                .build())
                        .build());
            } catch (Exception ex) {
                log.warn("Failed sending INVOICE_CREATED notification for {}: {}", invoiceNumber, ex.getMessage());
            }
        }
    }
}
