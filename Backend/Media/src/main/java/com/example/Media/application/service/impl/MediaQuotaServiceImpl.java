package com.example.Media.application.service.impl;

import com.example.Media.application.service.interfaces.IMediaQuotaService;
import com.example.Media.infrastructure.client.BillingQuotaClient;
import com.example.Media.infrastructure.client.dto.QuotaPolicyClientDTO;
import com.example.Media.infrastructure.client.dto.StorageThresholdAlertClientRequest;
import com.example.Media.infrastructure.persistence.repository.MediaRepository;
import com.example.Media.shared.exception.DomainValidationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class MediaQuotaServiceImpl implements IMediaQuotaService {

    private static final String ACTION_BLOCK_UPLOADS = "BLOCK_UPLOADS";

    private final MediaRepository mediaRepository;
    private final BillingQuotaClient billingQuotaClient;

    @Value("${media.storage.limit.bytes:107374182400}")
    private long platformStorageLimitBytes;

    @Override
    public void enforceUploadQuota(String userId, long additionalBytes) {
        if (additionalBytes <= 0) {
            throw new DomainValidationException("File size must be positive");
        }
        long currentUsage = getCurrentUsageBytes(userId);
        if (currentUsage + additionalBytes > platformStorageLimitBytes) {
            throw new DomainValidationException("Platform storage quota exceeded (limit: "
                    + formatBytes(platformStorageLimitBytes) + ")");
        }

        Optional<QuotaPolicyClientDTO> policyOpt = billingQuotaClient.fetchQuotaPolicy(userId);
        if (policyOpt.isEmpty()) {
            return;
        }
        QuotaPolicyClientDTO policy = policyOpt.get();
        if (!policy.storageLimitEnabled()
                || policy.storageLimitBytes() <= 0
                || policy.storageLimitBytes() >= platformStorageLimitBytes) {
            return;
        }

        if (currentUsage + additionalBytes > policy.storageLimitBytes()) {
            if (ACTION_BLOCK_UPLOADS.equalsIgnoreCase(policy.actionOnLimit())) {
                int percentUsed = (int) Math.min(100, ((currentUsage + additionalBytes) * 100L) / policy.storageLimitBytes());
                billingQuotaClient.sendThresholdAlert(new StorageThresholdAlertClientRequest(
                        userId,
                        currentUsage + additionalBytes,
                        policy.storageLimitBytes(),
                        percentUsed,
                        "Upload blocked by Cost Control guardrail (" + formatBytes(policy.storageLimitBytes()) + ")"
                ));
                throw new DomainValidationException("Storage limit guardrail exceeded (configured limit: "
                        + formatBytes(policy.storageLimitBytes()) + ")");
            }
        }
    }

    @Override
    public void notifyThresholdAfterUpload(String userId, long updatedUsedBytes) {
        Optional<QuotaPolicyClientDTO> policyOpt = billingQuotaClient.fetchQuotaPolicy(userId);
        if (policyOpt.isEmpty()) {
            return;
        }
        QuotaPolicyClientDTO policy = policyOpt.get();
        long referenceLimit = (policy.storageLimitEnabled()
                && policy.storageLimitBytes() > 0
                && policy.storageLimitBytes() < platformStorageLimitBytes)
                ? policy.storageLimitBytes()
                : platformStorageLimitBytes;

        if (referenceLimit <= 0) {
            return;
        }
        int percentUsed = (int) Math.min(1000, (updatedUsedBytes * 100L) / referenceLimit);

        if (policy.storageLimitEnabled()
                && policy.storageLimitBytes() > 0
                && policy.storageLimitBytes() < platformStorageLimitBytes
                && updatedUsedBytes >= policy.storageLimitBytes()
                && !ACTION_BLOCK_UPLOADS.equalsIgnoreCase(policy.actionOnLimit())) {
            billingQuotaClient.sendThresholdAlert(new StorageThresholdAlertClientRequest(
                    userId, updatedUsedBytes, referenceLimit, percentUsed,
                    "Storage usage exceeded Cost Control threshold"));
            return;
        }

        if (policy.storageUsageAlertEnabled()
                && policy.storageUsageAlertThresholdPercent() > 0
                && percentUsed >= policy.storageUsageAlertThresholdPercent()) {
            billingQuotaClient.sendThresholdAlert(new StorageThresholdAlertClientRequest(
                    userId, updatedUsedBytes, referenceLimit, percentUsed,
                    "Storage usage crossed " + policy.storageUsageAlertThresholdPercent() + "% alert threshold"));
        }
    }

    @Override
    public long resolveEffectiveDisplayLimitBytes(String userId) {
        Optional<QuotaPolicyClientDTO> policyOpt = billingQuotaClient.fetchQuotaPolicy(userId);
        if (policyOpt.isPresent()) {
            QuotaPolicyClientDTO policy = policyOpt.get();
            if (policy.storageLimitEnabled()
                    && policy.storageLimitBytes() > 0
                    && policy.storageLimitBytes() < platformStorageLimitBytes) {
                return policy.storageLimitBytes();
            }
        }
        return platformStorageLimitBytes;
    }

    private long getCurrentUsageBytes(String userId) {
        Long sum = mediaRepository.sumSizeBytesByUserIdAndDeletedAtIsNull(userId);
        return sum != null ? sum : 0L;
    }

    private String formatBytes(long bytes) {
        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        return String.format("%.2f GB", gb);
    }
}
