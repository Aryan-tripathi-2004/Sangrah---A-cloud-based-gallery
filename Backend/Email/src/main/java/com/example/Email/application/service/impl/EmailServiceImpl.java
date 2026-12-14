package com.example.Email.application.service.impl;

import com.example.Email.api.dto.EmailSendRequest;
import com.example.Email.api.dto.EmailSendResponse;
import com.example.Email.api.dto.response.EmailServiceInfoResponse;
import com.example.Email.application.service.interfaces.IAsyncEmailSender;
import com.example.Email.application.service.interfaces.IEmailService;
import com.example.Email.infrastructure.persistence.document.EmailLogDocument;
import com.example.Email.infrastructure.persistence.repository.EmailLogRepository;
import com.example.Email.shared.enums.EmailStatus;
import com.example.Email.shared.enums.EmailType;
import com.example.Email.shared.exception.EmailProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Concrete implementation of {@link IEmailService}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailServiceImpl implements IEmailService {

    private static final DateTimeFormatter DISPLAY_DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a z", Locale.ENGLISH);

    private final TemplateEngine templateEngine;
    private final EmailLogRepository emailLogRepository;
    private final IAsyncEmailSender asyncEmailSender;

    @Value("${app.email.from}")
    private String emailFrom;

    @Value("${app.email.from.name}")
    private String emailFromName;

    @Value("${app.frontend.url}")
    private String frontendUrl;

    @Value("${app.email.support}")
    private String supportEmail;

    @Value("${app.email.currency-symbol:₹}")
    private String defaultCurrencySymbol;

    @Value("${app.email.timezone:Asia/Kolkata}")
    private String displayTimeZone;

    @Override
    public EmailSendResponse dispatchEmail(EmailSendRequest request) {
        return switch (request.emailType()) {
            case INVOICE_PAID -> sendInvoicePaidEmail(
                    request.invoiceId(),
                    request.userEmail(),
                    request.amount(),
                    request.pdfContent(),
                    request.currencySymbol(),
                    request.paidAt());
            case INVOICE_CREATED -> sendInvoiceCreatedEmail(
                    request.invoiceId(),
                    request.userEmail(),
                    request.amount(),
                    "Invoice Due",
                    request.currencySymbol());
            case PAYMENT_FAILED -> sendPaymentFailedEmail(
                    request.invoiceId(),
                    request.userId(),
                    request.userEmail(),
                    request.body());
            default -> sendNotificationEmail(
                    request.userEmail(), request.emailType(), request.subject(), request.body());
        };
    }

    @Override
    public EmailSendResponse sendInvoicePaidEmail(
            String invoiceId,
            String userId,
            String userEmail,
            BigDecimal amount,
            byte[] pdfContent
    ) {
        return sendInvoicePaidEmail(invoiceId, userEmail, amount, pdfContent, null, null);
    }

    private EmailSendResponse sendInvoicePaidEmail(
            String invoiceId,
            String userEmail,
            BigDecimal amount,
            byte[] pdfContent,
            String currencySymbol,
            String paidAt
    ) {
        log.info("📧 [EMAIL SERVICE] Sending payment confirmation email to: {}", userEmail);

        try {
            String formattedPaidDate = formatTimestamp(paidAt);
            Map<String, Object> variables = new HashMap<>();
            variables.put("invoiceId", safeText(invoiceId, "N/A"));
            variables.put("amount", formatAmount(amount, currencySymbol));
            variables.put("paidDate", formattedPaidDate);
            variables.put("paymentDate", formattedPaidDate);
            variables.put("downloadLink", buildBillingActionUrl(invoiceId));
            variables.put("supportEmail", supportEmail);

            String subject = "Payment Confirmation - Invoice " + safeText(invoiceId, "");
            String attachmentFilename = (invoiceId != null && !invoiceId.isBlank())
                    ? "invoice-" + invoiceId.trim() + ".pdf"
                    : "invoice.pdf";

            return queueTemplatedEmail(
                    EmailType.INVOICE_PAID,
                    userEmail,
                    invoiceId,
                    subject.trim(),
                    "payment-success",
                    variables,
                    attachmentFilename,
                    pdfContent,
                    "Payment confirmation email queued for delivery to: " + userEmail
            );
        } catch (Exception e) {
            throw new EmailProcessingException("Failed to send invoice-paid email", e);
        }
    }

    @Override
    public EmailSendResponse sendInvoiceCreatedEmail(
            String invoiceId,
            String userId,
            String userEmail,
            BigDecimal amount,
            String dueDate
    ) {
        return sendInvoiceCreatedEmail(invoiceId, userEmail, amount, dueDate, null);
    }

    private EmailSendResponse sendInvoiceCreatedEmail(
            String invoiceId,
            String userEmail,
            BigDecimal amount,
            String dueDate,
            String currencySymbol
    ) {
        log.info("📧 [EMAIL SERVICE] Sending invoice-created email to: {}", userEmail);

        try {
            Map<String, Object> variables = new HashMap<>();
            variables.put("invoiceId", safeText(invoiceId, "N/A"));
            variables.put("amount", formatAmount(amount, currencySymbol));
            variables.put("dueDate", safeText(dueDate, "Due on Receipt"));
            variables.put("payLink", buildBillingActionUrl(invoiceId));
            variables.put("supportEmail", supportEmail);

            String subject = "Invoice " + safeText(invoiceId, "") + " - Payment Due";
            return queueTemplatedEmail(
                    EmailType.INVOICE_CREATED,
                    userEmail,
                    invoiceId,
                    subject.trim(),
                    "invoice-created",
                    variables,
                    null,
                    null,
                    "Invoice created email queued for delivery"
            );
        } catch (Exception e) {
            throw new EmailProcessingException("Failed to send invoice-created email", e);
        }
    }

    @Override
    public EmailSendResponse sendPaymentFailedEmail(
            String invoiceId,
            String userId,
            String userEmail,
            String failureReason
    ) {
        log.info("📧 [EMAIL SERVICE] Sending payment-failed alert to: {}", userEmail);

        try {
            Map<String, Object> variables = new HashMap<>();
            variables.put("invoiceId", safeText(invoiceId, "N/A"));
            variables.put("failureReason", safeText(failureReason, "Payment processing failed"));
            variables.put("retryLink", buildBillingActionUrl(invoiceId));
            variables.put("supportEmail", supportEmail);

            String subject = "Payment Failed - Invoice " + safeText(invoiceId, "");
            return queueTemplatedEmail(
                    EmailType.PAYMENT_FAILED,
                    userEmail,
                    invoiceId,
                    subject.trim(),
                    "payment-failed",
                    variables,
                    null,
                    null,
                    "Payment failed notification queued for delivery"
            );
        } catch (Exception e) {
            throw new EmailProcessingException("Failed to send payment-failed email", e);
        }
    }

    @Override
    public EmailSendResponse sendNotificationEmail(
            String userEmail,
            EmailType notificationType,
            String subject,
            String messageBody
    ) {
        EmailType resolvedType = notificationType != null ? notificationType : EmailType.NOTIFICATION;
        log.info("📧 [EMAIL SERVICE] Sending notification email to: {} | type: {}", userEmail, resolvedType.name());

        try {
            String resolvedSubject = safeText(subject, "Notification from Sangrah");
            Map<String, Object> variables = new HashMap<>();
            variables.put("subject", resolvedSubject);
            variables.put("messageBody", messageBody != null ? messageBody : "");

            String templateName = resolveNotificationTemplate(resolvedType);

            return queueTemplatedEmail(
                    resolvedType,
                    userEmail,
                    null,
                    resolvedSubject,
                    templateName,
                    variables,
                    null,
                    null,
                    "Notification email queued for delivery to: " + userEmail
            );
        } catch (Exception e) {
            throw new EmailProcessingException("Failed to send notification email", e);
        }
    }

    private String resolveNotificationTemplate(EmailType resolvedType) {
        if (resolvedType == null) {
            return "generic-notification";
        }
        return switch (resolvedType) {
            case ACCOUNT_DELETION_SCHEDULED -> "account-deletion-scheduled";
            case PASSWORD_CHANGED -> "password-changed";
            default -> "generic-notification";
        };
    }

    private EmailSendResponse queueTemplatedEmail(
            EmailType emailType,
            String userEmail,
            String invoiceId,
            String subject,
            String templateName,
            Map<String, Object> variables,
            String attachmentFilename,
            byte[] attachmentBytes,
            String queuedMessage
    ) {
        String emailLogId = UUID.randomUUID().toString();
        String htmlContent = renderTemplate(templateName, variables);

        logEmailDelivery(
                emailLogId,
                userEmail,
                emailType,
                EmailStatus.PENDING,
                invoiceId,
                subject,
                htmlContent,
                attachmentFilename,
                attachmentBytes
        );

        if (attachmentBytes != null && attachmentBytes.length > 0) {
            asyncEmailSender.sendEmailWithAttachmentAsync(
                    emailLogId,
                    emailFrom,
                    emailFromName,
                    userEmail,
                    subject,
                    htmlContent,
                    attachmentFilename,
                    attachmentBytes
            );
        } else {
            asyncEmailSender.sendHtmlEmailAsync(
                    emailLogId,
                    emailFrom,
                    emailFromName,
                    userEmail,
                    subject,
                    htmlContent
            );
        }

        log.info("✅ [EMAIL SERVICE] {} email offloaded for background delivery: {}", emailType, emailLogId);

        return new EmailSendResponse(
                EmailStatus.PENDING,
                emailLogId,
                Instant.now(),
                queuedMessage,
                null
        );
    }

    private String formatAmount(BigDecimal amount, String requestedCurrencySymbol) {
        String rawSymbol = (requestedCurrencySymbol != null && !requestedCurrencySymbol.isBlank())
                ? requestedCurrencySymbol.trim()
                : (defaultCurrencySymbol != null && !defaultCurrencySymbol.isBlank() ? defaultCurrencySymbol.trim() : "₹");
        String symbol = switch (rawSymbol.toUpperCase(Locale.ROOT)) {
            case "INR" -> "₹";
            case "USD" -> "$";
            default -> rawSymbol;
        };
        BigDecimal safeAmount = (amount != null ? amount : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        return symbol + safeAmount.toPlainString();
    }

    private String formatTimestamp(String rawTimestamp) {
        Instant instant = Instant.now();
        if (rawTimestamp != null && !rawTimestamp.isBlank()) {
            try {
                instant = Instant.parse(rawTimestamp.trim());
            } catch (DateTimeParseException ex) {
                return rawTimestamp.trim();
            }
        }
        ZoneId zone;
        try {
            zone = ZoneId.of(displayTimeZone != null && !displayTimeZone.isBlank() ? displayTimeZone.trim() : "Asia/Kolkata");
        } catch (DateTimeException ex) {
            zone = ZoneId.of("UTC");
        }
        return DISPLAY_DATE_FORMATTER.withZone(zone).format(instant);
    }

    private String buildBillingActionUrl(String invoiceId) {
        String base = (frontendUrl != null && !frontendUrl.isBlank()) ? frontendUrl.trim() : "http://localhost:4200";
        base = base.replaceAll("/+$", "");
        if (invoiceId != null && !invoiceId.isBlank()) {
            return base + "/billing?invoiceId=" + URLEncoder.encode(invoiceId.trim(), StandardCharsets.UTF_8);
        }
        return base + "/billing";
    }

    private static String safeText(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value.trim() : fallback;
    }

    @Override
    public void sendHtmlEmailAsync(String toEmail, String subject, String htmlContent) {
        String logId = java.util.UUID.randomUUID().toString();
        logEmailDelivery(logId, toEmail, EmailType.NOTIFICATION, EmailStatus.PENDING, null, subject, htmlContent, null, null);
        asyncEmailSender.sendHtmlEmailAsync(logId, emailFrom, emailFromName, toEmail, subject, htmlContent);
    }

    private String renderTemplate(String templateName, Map<String, Object> variables) {
        Context context = new Context();
        variables.forEach(context::setVariable);
        return templateEngine.process(templateName, context);
    }

    private void logEmailDelivery(
            String emailId,
            String toEmail,
            EmailType emailType,
            EmailStatus status,
            String invoiceId,
            String subject,
            String htmlContent,
            String attachmentFilename,
            byte[] attachmentBytes
    ) {
        try {
            EmailLogDocument emailLog = EmailLogDocument.builder()
                    .emailId(emailId)
                    .toEmail(toEmail)
                    .fromEmail(emailFrom)
                    .emailType(emailType)
                    .invoiceId(invoiceId)
                    .status(status)
                    .subject(subject)
                    .htmlContent(htmlContent)
                    .attachmentFilename(attachmentFilename)
                    .attachmentBytes(attachmentBytes)
                    .retryCount(0)
                    .sentAt(status == EmailStatus.SENT ? Instant.now() : null)
                    .createdAt(Instant.now())
                    .build();

            emailLogRepository.save(emailLog);
            log.info("📝 [EMAIL SERVICE] Email delivery logged: {}", emailId);
        } catch (Exception ex) {
            log.error("❌ [EMAIL SERVICE] Failed to log email delivery for {}: {}", emailId, ex.getMessage(), ex);
        }
    }

    @Override
    public EmailServiceInfoResponse getServiceInfo() {
        return EmailServiceInfoResponse.defaults();
    }

    @Override
    public String getHealth() {
        return "Email service is running";
    }
}
