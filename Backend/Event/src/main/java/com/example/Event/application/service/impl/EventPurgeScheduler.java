package com.example.Event.application.service.impl;

import com.example.Event.application.service.interfaces.IEventService;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.repository.EventRepository;
import com.example.Event.shared.enums.EventStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Permanently purges soft-deleted events and all attached media at 11:55 PM IST
 * in bounded deterministic batches so Events and Media share the same recovery window.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EventPurgeScheduler {

    private static final int MAX_BATCHES_PER_TICK = 20;

    private final EventRepository eventRepository;
    private final IEventService eventService;

    @Value("${event.purge.batch-size:50}")
    private int purgeBatchSize = 50;

    @Scheduled(cron = "${event.purge.cron:0 55 23 * * *}", zone = "${event.purge.zone:Asia/Kolkata}")
    public void purgeDeletedEventsAtCutoff() {
        int safeBatchSize = Math.max(1, purgeBatchSize);
        PageRequest pageRequest = PageRequest.of(
                0,
                safeBatchSize,
                Sort.by(Sort.Order.asc("scheduledPurgeAt"), Sort.Order.asc("_id")));
        Instant now = Instant.now();

        for (int batch = 0; batch < MAX_BATCHES_PER_TICK; batch++) {
            List<EventDocument> expired = eventRepository
                    .findByStatusAndScheduledPurgeAtLessThanEqual(EventStatus.DELETED, now, pageRequest)
                    .getContent();
            if (expired.isEmpty()) {
                return;
            }
            log.info("[Event Purge] Permanently purging batch {} ({} expired event(s))", batch + 1, expired.size());
            for (EventDocument event : expired) {
                try {
                    eventService.permanentlyDeleteEvent(event.getId(), event.getOwnerUserId());
                } catch (Exception ex) {
                    log.error("[Event Purge] Failed purging deleted event {}: {}", event.getId(), ex.getMessage());
                }
            }
            if (expired.size() < safeBatchSize) {
                return;
            }
        }
    }
}
