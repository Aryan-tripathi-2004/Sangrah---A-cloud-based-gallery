package com.example.Email.application.service.impl;

import com.example.Email.application.service.interfaces.IAsyncEmailSender;
import com.example.Email.infrastructure.persistence.document.EmailLogDocument;
import com.example.Email.infrastructure.persistence.repository.EmailLogRepository;
import com.example.Email.shared.enums.EmailStatus;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.Optional;

/**
 * Dedicated asynchronous email dispatcher component.
 * Offloads SMTP network I/O from Tomcat HTTP worker threads to the background thread pool.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AsyncEmailSender implements IAsyncEmailSender {

    private static final int MAX_STATUS_UPDATE_ATTEMPTS = 3;

    private final JavaMailSender mailSender;
    private final EmailLogRepository emailLogRepository;

    /**
     * Offloads execution to a dedicated background thread pool.
     */
    @Override
    @Async("emailTaskExecutor")
    public void sendHtmlEmailAsync(String emailLogId, String fromEmail, String fromName, String toEmail, String subject, String htmlContent) {
        dispatchMimeMessage(emailLogId, fromEmail, fromName, toEmail, subject, htmlContent, null, null);
    }

    /**
     * Offloads execution with attachment to a dedicated background thread pool.
     */
    @Override
    @Async("emailTaskExecutor")
    public void sendEmailWithAttachmentAsync(
            String emailLogId,
            String fromEmail,
            String fromName,
            String toEmail,
            String subject,
            String htmlContent,
            String attachmentFilename,
            byte[] attachmentBytes) {
        dispatchMimeMessage(emailLogId, fromEmail, fromName, toEmail, subject, htmlContent, attachmentFilename, attachmentBytes);
    }

    private void dispatchMimeMessage(
            String emailLogId,
            String fromEmail,
            String fromName,
            String toEmail,
            String subject,
            String htmlContent,
            String attachmentFilename,
            byte[] attachmentBytes) {
        boolean hasAttachment = attachmentBytes != null && attachmentBytes.length > 0;
        log.info("🚀 [ASYNC SENDER] Offloading {} email dispatch for log {} to {} on thread: {}",
                hasAttachment ? "attachment" : "HTML", emailLogId, toEmail, Thread.currentThread().getName());
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(fromEmail, fromName);
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(htmlContent, true);

            if (hasAttachment) {
                String safeFilename = (attachmentFilename != null && !attachmentFilename.isBlank())
                        ? attachmentFilename
                        : "attachment.pdf";
                helper.addAttachment(safeFilename, () -> new ByteArrayInputStream(attachmentBytes));
            }

            mailSender.send(message);
            log.info("✅ [ASYNC SENDER] Email dispatch succeeded for log ID {}: to={}", emailLogId, toEmail);
            updateEmailStatus(emailLogId, EmailStatus.SENT, null);
        } catch (Exception e) {
            log.error("❌ [ASYNC SENDER] Email dispatch failed for log ID {} ({}): {}",
                    emailLogId, toEmail, e.getMessage(), e);
            updateEmailStatus(emailLogId, EmailStatus.FAILED, e.getMessage());
        }
    }

    private void updateEmailStatus(String emailLogId, EmailStatus status, String errorMessage) {
        if (emailLogId == null || emailLogId.isBlank()) {
            log.warn("⚠️ [ASYNC SENDER] Cannot update delivery status {} with blank emailLogId", status);
            return;
        }

        for (int attempt = 1; attempt <= MAX_STATUS_UPDATE_ATTEMPTS; attempt++) {
            try {
                Optional<EmailLogDocument> logOpt = findLogDocument(emailLogId);
                if (logOpt.isEmpty()) {
                    log.warn("⚠️ [ASYNC SENDER] Email log record not found for id={}; status {} could not be persisted",
                            emailLogId, status);
                    return;
                }

                EmailLogDocument logDoc = logOpt.get();
                logDoc.setStatus(status);
                if (EmailStatus.SENT.equals(status)) {
                    logDoc.setSentAt(Instant.now());
                    logDoc.setFailureReason(null);
                    logDoc.setAttachmentBytes(null);
                } else {
                    logDoc.setFailureReason(errorMessage);
                }

                emailLogRepository.save(logDoc);
                log.debug("📝 [ASYNC SENDER] Email delivery status updated to {} for log: {}", status, emailLogId);
                return;
            } catch (OptimisticLockingFailureException ex) {
                log.warn("⚠️ [ASYNC SENDER] Optimistic lock conflict updating status for {} (attempt {}/{})",
                        emailLogId, attempt, MAX_STATUS_UPDATE_ATTEMPTS);
            } catch (Exception ex) {
                log.error("⚠️ [ASYNC SENDER] Failed to update delivery status for {}: {}", emailLogId, ex.getMessage());
                return;
            }
        }
    }

    private Optional<EmailLogDocument> findLogDocument(String emailLogId) {
        return emailLogRepository.findByEmailId(emailLogId)
                .or(() -> emailLogRepository.findById(emailLogId));
    }
}
