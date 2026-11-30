package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.InvoiceDTO;
import com.example.Billing.application.service.interfaces.IInvoiceNotificationService;
import com.example.Billing.infrastructure.client.AuthServiceClient;
import com.example.Billing.infrastructure.client.EmailServiceClient;
import com.example.Billing.infrastructure.client.dto.AuthUserResponse;
import com.example.Billing.infrastructure.persistence.document.InvoiceDocument;
import com.example.Billing.shared.util.BillingCalculator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;

/**
 * Handles customer email resolution and asynchronous/best-effort invoice & payment email dispatches.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InvoiceNotificationServiceImpl implements IInvoiceNotificationService {

    private static final Set<String> PLACEHOLDER_DOMAINS = Set.of(
            "example.com", "example.org", "example.net", "test.com", "localhost"
    );

    private static final Set<String> PLACEHOLDER_TLDS = Set.of(
            ".example", ".test", ".invalid", ".local"
    );

    private final AuthServiceClient authServiceClient;
    private final EmailServiceClient emailServiceClient;
    private final BillingCalculator calculator;

    @Value("${billing.fallback.email:billing@sangrah.com}")
    private String billingFallbackEmail;

    @Override
    public String resolveUserEmail(String userId, String cachedEmail) {
        if (isUsableCustomerEmail(cachedEmail)) {
            return cachedEmail.trim();
        }
        if (userId != null && !userId.isBlank()) {
            try {
                AuthUserResponse response = authServiceClient.getUserById(userId.trim());
                if (response != null && response.data() != null) {
                    String email = response.data().email();
                    if (isUsableCustomerEmail(email)) {
                        return email.trim();
                    }
                }
            } catch (Exception ex) {
                log.warn("Failed to resolve email from AuthService for user {}: {}", userId, ex.getMessage());
            }
        }
        return billingFallbackEmail;
    }

    @Override
    public void sendInvoiceGeneratedEmail(String userId, InvoiceDTO invoice) {
        if (invoice == null) {
            return;
        }
        String targetEmail = resolveUserEmail(userId, null);
        BigDecimal total = invoice.charges() != null ? invoice.charges().totalAmount() : BigDecimal.ZERO;
        dispatchEmail(invoice.invoiceId(), userId, targetEmail, total, null, "INVOICE_CREATED", null, null);
    }

    @Override
    public void sendPaidInvoiceReceiptEmail(InvoiceDocument invoice, byte[] pdfBytes) {
        if (invoice == null) {
            return;
        }
        String targetEmail = resolveUserEmail(invoice.getUserId(), invoice.getUserEmail());
        BigDecimal amount = invoice.getCharges() != null && invoice.getCharges().getTotalAmount() != null
                ? invoice.getCharges().getTotalAmount()
                : BigDecimal.ZERO;
        byte[] attachment = pdfBytes != null && pdfBytes.length > 0 ? pdfBytes : invoice.getPdfContent();
        String paidAt = invoice.getPaidDate() != null ? invoice.getPaidDate().toString() : Instant.now().toString();
        dispatchEmail(invoice.getInvoiceId(), invoice.getUserId(), targetEmail, amount, attachment, "INVOICE_PAID", null, paidAt);
    }

    @Override
    public void sendPaymentFailedNotification(InvoiceDocument invoice, String failureReason) {
        if (invoice == null) {
            return;
        }
        String targetEmail = resolveUserEmail(invoice.getUserId(), invoice.getUserEmail());
        BigDecimal amount = invoice.getCharges() != null && invoice.getCharges().getTotalAmount() != null
                ? invoice.getCharges().getTotalAmount()
                : BigDecimal.ZERO;
        dispatchEmail(invoice.getInvoiceId(), invoice.getUserId(), targetEmail, amount, null, "PAYMENT_FAILED", failureReason, null);
    }

    private void dispatchEmail(
            String invoiceId,
            String userId,
            String targetEmail,
            BigDecimal amount,
            byte[] pdfContent,
            String emailType,
            String body,
            String paidAt) {
        try {
            emailServiceClient.sendInvoicePaidEmail(
                    EmailServiceClient.EmailSendRequest.builder()
                            .invoiceId(invoiceId)
                            .userId(userId)
                            .userEmail(targetEmail)
                            .amount(amount)
                            .pdfContent(pdfContent)
                            .emailType(emailType)
                            .body(body)
                            .currencySymbol(calculator.getCurrencySymbol())
                            .paidAt(paidAt)
                            .build()
            );
            log.info("Dispatched {} email notification for invoice {} to {}", emailType, invoiceId, targetEmail);
        } catch (Exception ex) {
            log.warn("Failed to dispatch {} email for invoice {}: {}", emailType, invoiceId, ex.getMessage());
        }
    }

    private boolean isUsableCustomerEmail(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        String trimmed = candidate.trim();
        if (billingFallbackEmail != null && trimmed.equalsIgnoreCase(billingFallbackEmail.trim())) {
            return false;
        }
        int atIdx = trimmed.indexOf('@');
        if (atIdx <= 0 || atIdx >= trimmed.length() - 1) {
            return false;
        }
        String domain = trimmed.substring(atIdx + 1).toLowerCase(Locale.ROOT);
        if (PLACEHOLDER_DOMAINS.contains(domain)) {
            return false;
        }
        return PLACEHOLDER_TLDS.stream().noneMatch(domain::endsWith);
    }
}
