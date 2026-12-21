package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.application.service.interfaces.IMediaRestoreOrchestrator;
import com.example.Billing.infrastructure.client.EventServiceClient;
import com.example.Billing.infrastructure.client.GalleryServiceClient;
import com.example.Billing.infrastructure.client.MediaServiceClient;
import com.example.Billing.infrastructure.client.dto.EventMediaRestoreRequest;
import com.example.Billing.infrastructure.client.dto.MediaStorageUsageDTO;
import com.example.Billing.shared.enums.MediaDomain;
import com.example.Billing.shared.exception.PurgeWindowActiveException;
import com.example.Billing.shared.exception.ResourceNotFoundException;
import com.example.Billing.shared.exception.UpstreamServiceException;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Coordinates safe Recycle Bin restoration and permanent deletion with strict same-day cutoff,
 * quota enforcement, MediaService-first ordering, and compensating rollback if domain metadata fails.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaRestoreOrchestratorImpl implements IMediaRestoreOrchestrator {

    private static final LocalTime NIGHTLY_PURGE_CUTOFF = LocalTime.of(23, 55);
    private static final ZoneId DEFAULT_IST_ZONE = ZoneId.of("Asia/Kolkata");

    private final MediaServiceClient mediaServiceClient;
    private final EventServiceClient eventServiceClient;
    private final GalleryServiceClient galleryServiceClient;

    @Value("${app.timezone:Asia/Kolkata}")
    private String appTimezone = "Asia/Kolkata";

    private Clock clock = Clock.systemUTC();

    @Override
    public boolean isWithinRestoreWindow(StorageUsageLedgerDTO doc) {
        return isWithinSameDayTrashWindow(doc);
    }

    @Override
    public boolean canPermanentlyDelete(StorageUsageLedgerDTO doc) {
        return isWithinSameDayTrashWindow(doc);
    }

    @Override
    public boolean isPermanentlyDeleted(StorageUsageLedgerDTO doc) {
        if (doc == null) {
            return false;
        }
        return doc.permanentlyDeletedAt() != null
                || (doc.endAt() != null && !isWithinSameDayTrashWindow(doc));
    }

    private boolean isWithinSameDayTrashWindow(StorageUsageLedgerDTO doc) {
        if (doc == null || doc.endAt() == null || doc.permanentlyDeletedAt() != null) {
            return false;
        }
        ZoneId zone = resolveZone();
        Instant now = clock.instant();
        LocalDate deletedDate = LocalDate.ofInstant(doc.endAt(), zone);
        LocalDate today = LocalDate.ofInstant(now, zone);
        LocalTime nowTime = LocalTime.ofInstant(now, zone);
        return deletedDate.equals(today) && nowTime.isBefore(NIGHTLY_PURGE_CUTOFF);
    }

    @Override
    public void restoreMedia(String userId, String mediaId) {
        log.info("Orchestrating restore for deleted media {} by user {}", mediaId, userId);
        StorageUsageLedgerDTO entry = verifyEligibleForSameDayTrashAction(userId, mediaId, "Restore");

        enforceQuotaBeforeRestore(userId, entry.sizeBytes());

        try {
            mediaServiceClient.restoreMedia(mediaId, userId);
        } catch (FeignException.NotFound ex) {
            throw new ResourceNotFoundException("Deleted media not found in MediaService: " + mediaId);
        } catch (Exception ex) {
            log.error("MediaService restore failed for media {}: {}", mediaId, ex.getMessage(), ex);
            throw new UpstreamServiceException("Failed to restore physical media file", ex);
        }

        try {
            restoreDomainEntity(userId, mediaId, entry);
        } catch (RuntimeException ex) {
            compensateMediaRestore(userId, mediaId, ex);
            throw ex;
        }
    }

    @Override
    public void permanentlyDeleteMedia(String userId, String mediaId) {
        log.info("Orchestrating permanent delete for media {} by user {}", mediaId, userId);
        verifyEligibleForSameDayTrashAction(userId, mediaId, "Permanent delete");

        try {
            mediaServiceClient.permanentlyDeleteMedia(mediaId, userId);
        } catch (FeignException.NotFound ex) {
            throw new ResourceNotFoundException("Media not found for permanent deletion: " + mediaId);
        } catch (Exception ex) {
            log.error("Permanent deletion failed for media {}: {}", mediaId, ex.getMessage(), ex);
            throw new UpstreamServiceException("Failed to permanently delete media file", ex);
        }
    }

    private StorageUsageLedgerDTO verifyEligibleForSameDayTrashAction(
            String userId, String mediaId, String actionName) {
        assertNotInNightlyPurgeWindow(actionName);

        StorageUsageLedgerDTO entry = fetchLedgerItemOrThrow(userId, mediaId);
        if (entry.endAt() == null) {
            throw new IllegalStateException("Media is active and not in the Recycle Bin");
        }
        if (entry.permanentlyDeletedAt() != null) {
            throw new IllegalStateException("Media has already been permanently deleted");
        }
        if (!isWithinSameDayTrashWindow(entry)) {
            throw new IllegalStateException(actionName + " window expired: deleted media can only be restored "
                    + "or permanently deleted on the same calendar day before the 11:55 PM IST nightly purge.");
        }
        return entry;
    }

    private StorageUsageLedgerDTO fetchLedgerItemOrThrow(String userId, String mediaId) {
        try {
            StorageUsageLedgerDTO entry = mediaServiceClient.getLedgerItem(mediaId, userId);
            if (entry == null) {
                throw new ResourceNotFoundException("Media item not found for user: " + mediaId);
            }
            return entry;
        } catch (FeignException.NotFound ex) {
            throw new ResourceNotFoundException("Media item not found in ledger: " + mediaId);
        } catch (Exception ex) {
            log.error("Failed to fetch ledger item {} for user {}: {}", mediaId, userId, ex.getMessage(), ex);
            throw new UpstreamServiceException("MediaService unavailable during restore verification", ex);
        }
    }

    private void enforceQuotaBeforeRestore(String userId, Long itemSizeBytes) {
        long size = itemSizeBytes != null ? itemSizeBytes : 0L;
        if (size <= 0) {
            return;
        }
        try {
            MediaStorageUsageDTO usage = mediaServiceClient.getStorageUsage(userId);
            if (usage == null) {
                return;
            }
            long used = usage.usedBytes() != null ? usage.usedBytes() : 0L;
            long limit = usage.limitBytes() != null ? usage.limitBytes() : Long.MAX_VALUE;
            if (used + size > limit) {
                throw new IllegalStateException("Insufficient storage quota remaining to restore this file");
            }
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Failed to verify storage quota before restoring file for user {}: {}", userId, ex.getMessage(), ex);
            throw new UpstreamServiceException("Unable to verify storage quota with MediaService", ex);
        }
    }

    private void restoreDomainEntity(String userId, String mediaId, StorageUsageLedgerDTO doc) {
        if (doc.domain() != null && doc.domain().isEventDomain()) {
            EventMediaRestoreRequest restoreRequest = new EventMediaRestoreRequest(
                    doc.entityRefId(),
                    doc.uploaderUserId(),
                    doc.classificationTag() != null ? doc.classificationTag().name() : null,
                    doc.fileName(),
                    doc.mimeType(),
                    doc.mediaType() != null ? doc.mediaType().name() : null
            );
            try {
                eventServiceClient.restoreEventMedia(mediaId, restoreRequest);
            } catch (Exception e) {
                log.error("Failed to restore media {} in EventService: {}", mediaId, e.getMessage(), e);
                throw new UpstreamServiceException("Failed to restore media back to its Event", e);
            }
        } else if (doc.domain() == MediaDomain.GALLERY) {
            String targetUserId = doc.userId() != null && !doc.userId().isBlank() ? doc.userId() : userId;
            try {
                galleryServiceClient.restoreMedia(mediaId, targetUserId);
            } catch (Exception e) {
                log.error("Failed to restore media {} in GalleryService: {}", mediaId, e.getMessage(), e);
                throw new UpstreamServiceException("Failed to restore media back to Gallery", e);
            }
        }
    }

    private void compensateMediaRestore(String userId, String mediaId, Exception domainFailure) {
        log.warn("Rolling back MediaService restore for media {} due to domain restore error: {}",
                mediaId, domainFailure.getMessage());
        try {
            mediaServiceClient.softDeleteMedia(mediaId, userId);
        } catch (Exception rollbackEx) {
            log.error("CRITICAL: Failed compensating soft-delete rollback in MediaService for media {}: {}",
                    mediaId, rollbackEx.getMessage(), rollbackEx);
        }
    }

    private void assertNotInNightlyPurgeWindow(String actionName) {
        ZoneId zone = resolveZone();
        Instant now = clock.instant();
        LocalTime nowTime = LocalTime.ofInstant(now, zone);
        if (!nowTime.isBefore(NIGHTLY_PURGE_CUTOFF)) {
            Instant resumesAt = ZonedDateTime.of(LocalDate.ofInstant(now, zone).plusDays(1), LocalTime.MIDNIGHT, zone).toInstant();
            throw new PurgeWindowActiveException(
                    actionName + " is unavailable during the 11:55 PM IST nightly purge. "
                            + "Deleted media can only be restored or permanently deleted before 11:55 PM IST on the day of deletion.",
                    resumesAt);
        }
    }

    private ZoneId resolveZone() {
        if (appTimezone == null || appTimezone.isBlank()) {
            return DEFAULT_IST_ZONE;
        }
        try {
            return ZoneId.of(appTimezone.trim());
        } catch (Exception ex) {
            return DEFAULT_IST_ZONE;
        }
    }

    void setClockForTest(Clock clock) {
        this.clock = clock != null ? clock : Clock.systemUTC();
    }
}
