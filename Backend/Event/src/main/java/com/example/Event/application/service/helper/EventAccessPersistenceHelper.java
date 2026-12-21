package com.example.Event.application.service.helper;

import com.example.Event.infrastructure.persistence.document.EventAccessRequestDocument;
import com.example.Event.infrastructure.persistence.repository.EventAccessRequestRepository;
import com.example.Event.shared.enums.ApprovalDuration;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.exception.DomainValidationException;
import com.example.Event.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Isolates local MongoDB mutations for event access requests in short transactions so
 * remote Auth, Email, Notification, and ActivityLog calls never execute inside a DB transaction.
 */
@Component
@RequiredArgsConstructor
public class EventAccessPersistenceHelper {

    private final EventAccessRequestRepository accessRequestRepository;

    @Transactional
    public EventAccessRequestDocument saveNewAccessRequest(EventAccessRequestDocument request) {
        return accessRequestRepository.save(request);
    }

    @Transactional
    public EventAccessRequestDocument resetForReRequest(
            String eventId, String requesterUserId, String message, String missingRecordMessage) {
        EventAccessRequestDocument existing = accessRequestRepository
                .findByEventIdAndRequesterUserId(eventId, requesterUserId)
                .orElseThrow(() -> new DomainValidationException(missingRecordMessage));

        if (ApprovalStatus.PENDING == existing.getStatus()) {
            throw new DomainValidationException("Your request is already pending approval");
        }
        if (isApprovedAndActive(existing)) {
            throw new DomainValidationException("Your access is still active");
        }

        Instant now = Instant.now();
        existing.setStatus(ApprovalStatus.PENDING);
        existing.setRequestedAt(now);
        existing.setUpdatedAt(now);
        existing.setMessage(message);
        existing.setRejectionReason(null);
        existing.setDecisionAt(null);
        existing.setDecidedByUserId(null);
        existing.setRevokedAt(null);
        existing.setRevokedByUserId(null);
        existing.setAccessExpiresAt(null);
        existing.setApprovalDuration(null);
        return accessRequestRepository.save(existing);
    }

    @Transactional
    public EventAccessRequestDocument approveRequest(
            String eventId,
            String requestId,
            String approverUserId,
            ApprovalDuration approvalDuration,
            Instant accessExpiresAt) {
        EventAccessRequestDocument request = findAndVerifyEvent(eventId, requestId);
        Instant now = Instant.now();
        request.setStatus(ApprovalStatus.APPROVED);
        request.setApprovalDuration(approvalDuration);
        request.setAccessExpiresAt(ApprovalDuration.UNTIL_DATE == approvalDuration ? accessExpiresAt : null);
        request.setDecisionAt(now);
        request.setDecidedByUserId(approverUserId);
        request.setUpdatedAt(now);
        return accessRequestRepository.save(request);
    }

    @Transactional
    public EventAccessRequestDocument rejectRequest(
            String eventId,
            String requestId,
            String approverUserId,
            String rejectionReason) {
        EventAccessRequestDocument request = findAndVerifyEvent(eventId, requestId);
        Instant now = Instant.now();
        request.setStatus(ApprovalStatus.REJECTED);
        request.setRejectionReason(rejectionReason);
        request.setDecisionAt(now);
        request.setDecidedByUserId(approverUserId);
        request.setUpdatedAt(now);
        return accessRequestRepository.save(request);
    }

    @Transactional
    public EventAccessRequestDocument revokeRequest(
            String eventId, String requestId, String revokerUserId) {
        EventAccessRequestDocument request = findAndVerifyEvent(eventId, requestId);
        if (ApprovalStatus.APPROVED != request.getStatus()) {
            throw new DomainValidationException("Only approved requests can be revoked");
        }
        Instant now = Instant.now();
        request.setStatus(ApprovalStatus.REVOKED);
        request.setAccessExpiresAt(now);
        request.setRevokedAt(now);
        request.setRevokedByUserId(revokerUserId);
        request.setUpdatedAt(now);
        return accessRequestRepository.save(request);
    }

    private EventAccessRequestDocument findAndVerifyEvent(String eventId, String requestId) {
        EventAccessRequestDocument request = accessRequestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request not found: " + requestId));
        if (!eventId.equals(request.getEventId())) {
            throw new DomainValidationException("Request does not belong to this event");
        }
        return request;
    }

    private boolean isApprovedAndActive(EventAccessRequestDocument request) {
        if (ApprovalStatus.APPROVED != request.getStatus()) {
            return false;
        }
        return request.getAccessExpiresAt() == null || Instant.now().isBefore(request.getAccessExpiresAt());
    }
}
