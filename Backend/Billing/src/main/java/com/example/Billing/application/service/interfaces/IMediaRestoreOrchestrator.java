package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;

/**
 * Orchestrates recycle-bin validation, quota checks, restore window cutoffs, and cross-service restore/purge.
 */
public interface IMediaRestoreOrchestrator {

    boolean isWithinRestoreWindow(StorageUsageLedgerDTO doc);

    void restoreMedia(String userId, String mediaId);

    void permanentlyDeleteMedia(String userId, String mediaId);
}
