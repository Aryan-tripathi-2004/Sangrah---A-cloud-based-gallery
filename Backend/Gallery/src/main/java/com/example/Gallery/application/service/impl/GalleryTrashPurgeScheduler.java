package com.example.Gallery.application.service.impl;

import com.example.Gallery.infrastructure.persistence.document.GalleryMediaDocument;
import com.example.Gallery.infrastructure.persistence.repository.GalleryMediaRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Cleans up Gallery soft-deleted item metadata in lockstep with MediaService's 11:55 PM IST purge.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GalleryTrashPurgeScheduler {

    private final GalleryMediaRepository mediaRepository;

    @Scheduled(cron = "${gallery.purge.cron:0 55 23 * * *}", zone = "${gallery.purge.zone:Asia/Kolkata}")
    public void purgeSoftDeletedGalleryItems() {
        List<GalleryMediaDocument> expired = mediaRepository.findByDeletedAtBefore(Instant.now());
        if (!expired.isEmpty()) {
            mediaRepository.deleteAll(expired);
            log.info("[Gallery Purge] Purged {} soft-deleted gallery record(s) at nightly cutoff", expired.size());
        }
    }
}
