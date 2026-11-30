package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.api.dto.response.StorageUsageSummaryResponse;
import com.example.Billing.application.service.interfaces.IStorageMeteringService;
import com.example.Billing.infrastructure.client.MediaServiceClient;
import com.example.Billing.infrastructure.client.dto.MediaStorageUsageDTO;
import com.example.Billing.infrastructure.client.dto.SpringPageDTO;
import com.example.Billing.shared.exception.BillingProcessingException;
import com.example.Billing.shared.util.PaginationUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * Service implementation for storage metering and ledger data aggregation.
 * Encapsulates calculation of user storage consumption and retrieval of audit ledger details from MediaService.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StorageMeteringServiceImpl implements IStorageMeteringService {

    private final MediaServiceClient mediaServiceClient;

    @Value("${billing.storage.limit.bytes}")
    private long storageLimitBytes;

    @Override
    public StorageUsageSummaryResponse getStorageUsageSummary(String userId) {
        log.info("📊 [Storage Metering] Fetching storage summary for user: {}", userId);
        try {
            MediaStorageUsageDTO remoteUsage = mediaServiceClient.getStorageUsage(userId);
            if (remoteUsage != null && remoteUsage.usedBytes() != null) {
                return new StorageUsageSummaryResponse(remoteUsage.usedBytes(),
                        remoteUsage.limitBytes() != null ? remoteUsage.limitBytes() : storageLimitBytes);
            }
            return new StorageUsageSummaryResponse(0L, storageLimitBytes);
        } catch (Exception e) {
            log.error("Failed to fetch storage summary from MediaService for user {}: {}", userId, e.getMessage(), e);
            throw new BillingProcessingException("Unable to retrieve storage usage from MediaService: " + e.getMessage(), e);
        }
    }

    @Override
    public List<StorageUsageLedgerDTO> getStorageUsageDetails(String userId) {
        log.info("📊 [Storage Metering] Fetching detailed storage usage records for user: {}", userId);
        try {
            List<StorageUsageLedgerDTO> all = mediaServiceClient.getAllUserStorageLedger(userId, Instant.EPOCH, Instant.now());
            return all != null ? all : Collections.emptyList();
        } catch (Exception e) {
            log.error("Failed to fetch storage ledger from MediaService for user {}: {}", userId, e.getMessage(), e);
            throw new BillingProcessingException("Unable to retrieve storage usage details from MediaService: " + e.getMessage(), e);
        }
    }

    @Override
    public Page<StorageUsageLedgerDTO> getStorageUsageDetails(String userId, Pageable pageable) {
        Pageable bounded = PaginationUtils.clamp(pageable, 50, PaginationUtils.MAX_PAGE_SIZE);
        log.info("📊 [Storage Metering] Fetching paginated storage usage records for user: {} (page: {}, size: {})",
                userId, bounded.getPageNumber(), bounded.getPageSize());
        try {
            SpringPageDTO<StorageUsageLedgerDTO> remoteEntries = mediaServiceClient.getUserStorageLedger(
                    userId, Instant.EPOCH, Instant.now(), bounded.getPageNumber(), bounded.getPageSize());
            if (remoteEntries != null) {
                return remoteEntries.toPage(bounded);
            }
            return Page.empty(bounded);
        } catch (Exception e) {
            log.error("Failed to fetch paginated storage ledger from MediaService for user {}: {}", userId, e.getMessage(), e);
            throw new BillingProcessingException("Unable to retrieve paginated storage usage from MediaService: " + e.getMessage(), e);
        }
    }
}
