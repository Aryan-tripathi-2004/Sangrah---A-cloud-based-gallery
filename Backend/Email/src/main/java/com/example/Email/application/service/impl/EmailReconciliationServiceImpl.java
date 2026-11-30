package com.example.Email.application.service.impl;

import com.example.Email.application.service.interfaces.IAsyncEmailSender;
import com.example.Email.application.service.interfaces.IEmailReconciliationService;
import com.example.Email.infrastructure.persistence.document.EmailLogDocument;
import com.example.Email.infrastructure.persistence.repository.EmailLogRepository;
import com.example.Email.shared.enums.EmailStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Scheduled reconciliation worker that recovers emails marooned in {@link EmailStatus#PENDING}.
 *
 * <p>Eliminates the "Zombie State via Unhandled Async Failures" anti-pattern. If a JVM crashes,
 * deployment occurs, or thread pool queues reject tasks after a database commit, this reconciler
 * detects the stranded records, increments retry counters, and resubmits them for delivery.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.email.reconciliation.enabled", havingValue = "true", matchIfMissing = true)
public class EmailReconciliationServiceImpl implements IEmailReconciliationService {

    private final EmailLogRepository emailLogRepository;
    private final IAsyncEmailSender asyncEmailSender;

    @Value("${app.email.from}")
    private String defaultFromEmail;

    @Value("${app.email.from.name}")
    private String defaultFromName;

    @Value("${app.email.reconciliation.threshold-minutes}")
    private long pendingThresholdMinutes;

    @Value("${app.email.reconciliation.max-retries}")
    private int maxRetries;

    @Value("${app.email.reconciliation.batch-size}")
    private int batchSize;

    @Override
    @Scheduled(cron = "${app.email.reconciliation.cron}")
    public void reconcilePendingEmails() {
        Instant cutoffTime = Instant.now().minus(Duration.ofMinutes(pendingThresholdMinutes));
        log.debug("🔍 [RECONCILIATION] Scanning for emails stuck in PENDING before {}", cutoffTime);

        List<EmailLogDocument> stuckEmails;
        try {
            stuckEmails = emailLogRepository.findReconcilableEmails(
                    EmailStatus.PENDING, cutoffTime, cutoffTime, PageRequest.of(0, Math.max(1, batchSize))).getContent();
        } catch (Exception ex) {
            log.error("❌ [RECONCILIATION] Failed to query pending email logs: {}", ex.getMessage(), ex);
            return;
        }

        if (stuckEmails.isEmpty()) {
            log.debug("✅ [RECONCILIATION] No zombie email records found.");
            return;
        }

        log.warn("⚠️ [RECONCILIATION] Discovered {} zombie email(s) stuck in PENDING. Initiating reconciliation sweep...",
                stuckEmails.size());

        for (EmailLogDocument emailLog : stuckEmails) {
            reconcileSingleEmail(emailLog, cutoffTime);
        }
    }

    private void reconcileSingleEmail(EmailLogDocument emailLog, Instant cutoffTime) {
        String emailId = (emailLog.getEmailId() != null && !emailLog.getEmailId().isBlank())
                ? emailLog.getEmailId()
                : emailLog.getId();

        if (emailLog.getSentAt() != null) {
            log.info("🩹 [RECONCILIATION] Email {} already has sentAt={}; self-healing status to SENT without resending.",
                    emailId, emailLog.getSentAt());
            emailLog.setStatus(EmailStatus.SENT);
            emailLog.setFailureReason(null);
            emailLog.setAttachmentBytes(null);
            saveSafely(emailLog, emailId);
            return;
        }

        if (emailLog.getLastRetryAt() != null && !emailLog.getLastRetryAt().isBefore(cutoffTime)) {
            log.debug("⏳ [RECONCILIATION] Skipping email {} until retry cooldown elapses (lastRetryAt={}).",
                    emailId, emailLog.getLastRetryAt());
            return;
        }

        int currentRetries = emailLog.getRetryCount() != null ? emailLog.getRetryCount() : 0;

        if (currentRetries >= maxRetries) {
            log.warn("❌ [RECONCILIATION] Email {} exceeded max retries ({} >= {}). Marking as FAILED.",
                    emailId, currentRetries, maxRetries);
            emailLog.setStatus(EmailStatus.FAILED);
            emailLog.setFailureReason("Exceeded maximum reconciliation retry attempts (" + maxRetries + ")");
            emailLog.setAttachmentBytes(null);
            saveSafely(emailLog, emailId);
            return;
        }

        if (emailLog.getHtmlContent() == null || emailLog.getHtmlContent().isBlank()) {
            log.warn("⚠️ [RECONCILIATION] Email {} has no cached HTML content (legacy log). Marking as FAILED.", emailId);
            emailLog.setStatus(EmailStatus.FAILED);
            emailLog.setFailureReason("Cannot reconcile email without stored content payload");
            emailLog.setAttachmentBytes(null);
            saveSafely(emailLog, emailId);
            return;
        }

        int nextRetryCount = currentRetries + 1;
        emailLog.setRetryCount(nextRetryCount);
        emailLog.setLastRetryAt(Instant.now());
        if (!saveSafely(emailLog, emailId)) {
            return;
        }

        String fromEmail = emailLog.getFromEmail() != null ? emailLog.getFromEmail() : defaultFromEmail;
        String subject = emailLog.getSubject() != null ? emailLog.getSubject() : "Notification from Sangrah";

        try {
            if (emailLog.getAttachmentBytes() != null && emailLog.getAttachmentBytes().length > 0) {
                String filename = emailLog.getAttachmentFilename() != null ? emailLog.getAttachmentFilename() : "attachment.pdf";
                log.info("🚀 [RECONCILIATION] Requeuing email with attachment {} to {} (attempt {}/{})",
                        emailId, emailLog.getToEmail(), nextRetryCount, maxRetries);
                asyncEmailSender.sendEmailWithAttachmentAsync(
                        emailId,
                        fromEmail,
                        defaultFromName,
                        emailLog.getToEmail(),
                        subject,
                        emailLog.getHtmlContent(),
                        filename,
                        emailLog.getAttachmentBytes()
                );
            } else {
                log.info("🚀 [RECONCILIATION] Requeuing HTML email {} to {} (attempt {}/{})",
                        emailId, emailLog.getToEmail(), nextRetryCount, maxRetries);
                asyncEmailSender.sendHtmlEmailAsync(
                        emailId,
                        fromEmail,
                        defaultFromName,
                        emailLog.getToEmail(),
                        subject,
                        emailLog.getHtmlContent()
                );
            }
        } catch (Exception ex) {
            log.error("❌ [RECONCILIATION] Failed to requeue email {}: {}", emailId, ex.getMessage(), ex);
        }
    }

    private boolean saveSafely(EmailLogDocument emailLog, String emailId) {
        try {
            emailLogRepository.save(emailLog);
            return true;
        } catch (OptimisticLockingFailureException ex) {
            log.warn("⚠️ [RECONCILIATION] Concurrent state update detected for email {}; skipping duplicate work.", emailId);
            return false;
        }
    }
}
