package com.example.Billing.api.controller;

import com.example.Billing.api.dto.request.StorageThresholdAlertRequest;
import com.example.Billing.api.dto.response.QuotaPolicyDTO;
import com.example.Billing.application.service.interfaces.IBillingSettingsInitializer;
import com.example.Billing.application.service.interfaces.IInvoiceNotificationService;
import com.example.Billing.infrastructure.client.EmailServiceClient;
import com.example.Billing.infrastructure.client.NotificationServiceClient;
import com.example.Billing.infrastructure.persistence.document.UserBillingSettingsDocument;
import com.example.Billing.infrastructure.persistence.repository.InvoiceRepository;
import com.example.Billing.infrastructure.persistence.repository.PaymentRepository;
import com.example.Billing.infrastructure.persistence.repository.UserBillingSettingsRepository;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

/**
 * Internal endpoints exposing user storage guardrail policies to MediaService,
 * receiving threshold alert triggers, and cleaning up settings on account purge.
 */
@Slf4j
@RestController
@RequestMapping("/internal/api/v1/billing")
@RequiredArgsConstructor
public class InternalBillingController {

    private static final long DEFAULT_PLATFORM_LIMIT_BYTES = 107_374_182_400L; // 100 GB

    private final UserBillingSettingsRepository settingsRepository;
    private final InvoiceRepository invoiceRepository;
    private final PaymentRepository paymentRepository;
    private final IBillingSettingsInitializer settingsInitializer;
    private final NotificationServiceClient notificationServiceClient;
    private final EmailServiceClient emailServiceClient;
    private final IInvoiceNotificationService invoiceNotificationService;

    @Value("${billing.storage.limit.bytes:107374182400}")
    private long defaultStorageLimitBytes;

    @GetMapping("/settings/{userId}/quota-policy")
    public ResponseEntity<QuotaPolicyDTO> getQuotaPolicy(@PathVariable String userId) {
        UserBillingSettingsDocument settings = settingsRepository.findByUserId(userId)
                .orElseGet(() -> settingsInitializer.getOrInitialize(userId));
        long platformLimit = defaultStorageLimitBytes > 0 ? defaultStorageLimitBytes : DEFAULT_PLATFORM_LIMIT_BYTES;
        boolean guardrailEnabled = Boolean.TRUE.equals(settings.getStorageLimitEnabled());
        long requestedGuardrail = settings.getStorageLimitBytes() != null && settings.getStorageLimitBytes() > 0
                ? settings.getStorageLimitBytes()
                : platformLimit;
        // Cost Control guardrail only tightens capacity when strictly below the global platform cap.
        long effectiveLimit = (guardrailEnabled && requestedGuardrail < platformLimit)
                ? requestedGuardrail
                : platformLimit;
        boolean effectiveGuardrailActive = guardrailEnabled && requestedGuardrail < platformLimit;
        return ResponseEntity.ok(new QuotaPolicyDTO(
                effectiveGuardrailActive,
                effectiveLimit,
                settings.getActionOnLimit() != null ? settings.getActionOnLimit() : "SEND_ALERT",
                Boolean.TRUE.equals(settings.getStorageUsageAlertEnabled()),
                settings.getStorageUsageAlertThresholdPercent() != null ? settings.getStorageUsageAlertThresholdPercent() : 80
        ));
    }

    @PostMapping("/alerts/storage-threshold")
    public ResponseEntity<Void> triggerStorageThresholdAlert(@Valid @RequestBody StorageThresholdAlertRequest request) {
        UserBillingSettingsDocument settings = settingsInitializer.getOrInitialize(request.userId());
        String msg = String.format("Storage usage reached %d%% (%s)",
                request.percentUsed(),
                request.reason() != null ? request.reason() : "Configured Cost Control threshold crossed");

        if (Boolean.TRUE.equals(settings.getInAppAlertsEnabled()) || "SEND_ALERT".equalsIgnoreCase(settings.getActionOnLimit())) {
            try {
                notificationServiceClient.sendNotification(NotificationServiceClient.InternalNotificationRequest.builder()
                        .recipientUserId(request.userId())
                        .type("WARNING")
                        .payload(NotificationServiceClient.NotificationPayloadDTO.builder()
                                .message(msg)
                                .actionUrl("/billing")
                                .build())
                        .build());
            } catch (Exception ex) {
                log.warn("Failed dispatching in-app storage threshold notification for {}: {}", request.userId(), ex.getMessage());
            }
        }

        if (Boolean.TRUE.equals(settings.getEmailAlertsEnabled())) {
            try {
                String email = invoiceNotificationService.resolveUserEmail(request.userId(), settings.getAlertEmail());
                emailServiceClient.sendInvoicePaidEmail(EmailServiceClient.EmailSendRequest.builder()
                        .userId(request.userId())
                        .userEmail(email)
                        .emailType("GENERIC_NOTIFICATION")
                        .body("Sangrah Storage Threshold Alert: " + msg)
                        .amount(BigDecimal.ZERO)
                        .build());
            } catch (Exception ex) {
                log.warn("Failed dispatching email storage threshold alert for {}: {}", request.userId(), ex.getMessage());
            }
        }

        return ResponseEntity.accepted().build();
    }

    @DeleteMapping("/user/{userId}")
    public ResponseEntity<Void> purgeUserBillingData(@PathVariable String userId) {
        settingsRepository.findByUserId(userId).ifPresent(settingsRepository::delete);
        long deletedInvoices = invoiceRepository.deleteAllByUserId(userId);
        long deletedPayments = paymentRepository.deleteAllByUserId(userId);
        log.info("Purged billing settings, {} invoices, and {} payments for permanently deleted user {}",
                deletedInvoices, deletedPayments, userId);
        return ResponseEntity.noContent().build();
    }
}
