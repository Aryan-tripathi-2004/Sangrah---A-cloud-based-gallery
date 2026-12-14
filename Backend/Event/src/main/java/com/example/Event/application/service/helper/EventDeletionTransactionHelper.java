package com.example.Event.application.service.helper;

import com.example.Event.infrastructure.persistence.document.EventMediaApprovalDocument;
import com.example.Event.infrastructure.persistence.repository.EventAccessRequestRepository;
import com.example.Event.infrastructure.persistence.repository.EventActivityLogRepository;
import com.example.Event.infrastructure.persistence.repository.EventMediaApprovalRepository;
import com.example.Event.infrastructure.persistence.repository.EventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Separate Spring transactional boundary for permanent cascade deletions so
 * Spring AOP proxies enforce atomic MongoDB writes without self-invocation bypass.
 */
@Component
@RequiredArgsConstructor
public class EventDeletionTransactionHelper {

    private final EventMediaApprovalRepository approvalRepository;
    private final EventAccessRequestRepository accessRequestRepository;
    private final EventActivityLogRepository activityLogRepository;
    private final EventRepository eventRepository;

    @Transactional
    public void deleteEventCascadeRecords(String eventId, List<EventMediaApprovalDocument> approvals) {
        if (approvals != null && !approvals.isEmpty()) {
            approvalRepository.deleteAll(approvals);
        } else {
            approvalRepository.deleteAllByEventId(eventId);
        }
        accessRequestRepository.deleteAllByEventId(eventId);
        activityLogRepository.deleteAllByEventId(eventId);
        eventRepository.deleteById(eventId);
    }
}
