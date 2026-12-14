package com.example.Auth.application.service.impl;

import com.example.Auth.application.service.interfaces.IAccountPurgeCoordinator;
import com.example.Auth.infrastructure.client.BillingPurgeClient;
import com.example.Auth.infrastructure.client.EventPurgeClient;
import com.example.Auth.infrastructure.client.GalleryPurgeClient;
import com.example.Auth.infrastructure.client.MediaPurgeClient;
import com.example.Auth.infrastructure.client.NotificationInternalClient;
import com.example.Auth.infrastructure.persistence.document.AccountPurgeJobDocument;
import com.example.Auth.infrastructure.persistence.repository.AccountPurgeJobRepository;
import com.example.Auth.infrastructure.persistence.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Coordinates durable per-service cascade deletions via OpenFeign contracts.
 * Auth user tombstones and COMPLETED purge records are cleaned up in crash-safe order
 * (tombstone first, COMPLETED job second) ONLY once every downstream service confirms cleanup.
 */
@Slf4j
@Service
public class AccountPurgeCoordinatorImpl implements IAccountPurgeCoordinator {

    private static final int MAX_BACKOFF_EXPONENT = 6;
    private static final long BASE_RETRY_SECONDS = 30L;
    private static final int RETRY_BATCH_SIZE = 50;
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_COMPLETED = "COMPLETED";

    private final AccountPurgeJobRepository purgeJobRepository;
    private final UserRepository userRepository;
    private final Map<String, Consumer<String>> purgeSteps;

    public AccountPurgeCoordinatorImpl(
            AccountPurgeJobRepository purgeJobRepository,
            UserRepository userRepository,
            EventPurgeClient eventPurgeClient,
            GalleryPurgeClient galleryPurgeClient,
            MediaPurgeClient mediaPurgeClient,
            BillingPurgeClient billingPurgeClient,
            NotificationInternalClient notificationClient) {
        this.purgeJobRepository = purgeJobRepository;
        this.userRepository = userRepository;
        this.purgeSteps = new LinkedHashMap<>();
        this.purgeSteps.put("EVENT", eventPurgeClient::deleteUserEvents);
        this.purgeSteps.put("GALLERY", galleryPurgeClient::deleteUserGallery);
        this.purgeSteps.put("MEDIA", mediaPurgeClient::purgeUserMedia);
        this.purgeSteps.put("BILLING", billingPurgeClient::deleteUserBilling);
        this.purgeSteps.put("NOTIFICATION", notificationClient::deleteUserNotifications);
    }

    @Override
    public void enqueuePurgeJob(String userId) {
        findOrCreateJob(userId);
    }

    @Override
    public boolean executePurgeJob(String userId) {
        if (userId == null || userId.isBlank()) {
            return true;
        }
        AccountPurgeJobDocument job = findOrCreateJob(userId);
        Map<String, Boolean> completed = job.getCompletedServices() != null
                ? new LinkedHashMap<>(job.getCompletedServices())
                : new LinkedHashMap<>();

        StringBuilder errorSummary = new StringBuilder();
        boolean allSucceeded = true;

        for (Map.Entry<String, Consumer<String>> step : purgeSteps.entrySet()) {
            String serviceName = step.getKey();
            if (Boolean.TRUE.equals(completed.get(serviceName))) {
                continue;
            }
            try {
                step.getValue().accept(userId);
                completed.put(serviceName, true);
                log.info("[Account Purge] {} cleanup completed for user {}", serviceName, userId);
            } catch (Exception ex) {
                allSucceeded = false;
                completed.put(serviceName, false);
                if (!errorSummary.isEmpty()) {
                    errorSummary.append("; ");
                }
                errorSummary.append(serviceName).append(": ").append(ex.getMessage());
                log.error("[Account Purge] {} cleanup failed for user {} (retained tombstone for retry): {}",
                        serviceName, userId, ex.getMessage());
            }
        }

        Instant now = Instant.now();
        job.setCompletedServices(completed);
        job.setUpdatedAt(now);

        if (allSucceeded) {
            job.setStatus(STATUS_COMPLETED);
            job.setLastError(null);
            job.setNextRetryAt(now);
            purgeJobRepository.save(job);
            return true;
        }

        int nextAttempt = job.getAttempts() + 1;
        long delaySeconds = BASE_RETRY_SECONDS * (1L << Math.min(nextAttempt - 1, MAX_BACKOFF_EXPONENT));
        job.setStatus(STATUS_PENDING);
        job.setAttempts(nextAttempt);
        job.setNextRetryAt(now.plusSeconds(delaySeconds));
        job.setLastError(errorSummary.toString());
        purgeJobRepository.save(job);
        return false;
    }

    @Override
    public void finalizeUserTombstone(String userId) {
        if (userId == null || userId.isBlank()) {
            return;
        }
        userRepository.deleteById(userId);
        purgeJobRepository.deleteByUserId(userId);
        log.info("[Account Purge] Removed user tombstone and completed purge job for user {}", userId);
    }

    @Override
    public void retryPendingPurgeJobs() {
        PageRequest page = PageRequest.of(
                0,
                RETRY_BATCH_SIZE,
                Sort.by(Sort.Order.asc("nextRetryAt"), Sort.Order.asc("id")));
        List<AccountPurgeJobDocument> dueJobs = purgeJobRepository
                .findByStatusInAndNextRetryAtLessThanEqual(List.of(STATUS_PENDING, STATUS_COMPLETED), Instant.now(), page);
        if (dueJobs == null || dueJobs.isEmpty()) {
            return;
        }
        log.info("[Account Purge] Processing {} due durable purge job(s)", dueJobs.size());
        for (AccountPurgeJobDocument job : dueJobs) {
            try {
                if (STATUS_COMPLETED.equals(job.getStatus()) || executePurgeJob(job.getUserId())) {
                    finalizeUserTombstone(job.getUserId());
                }
            } catch (Exception ex) {
                log.error("[Account Purge] Error retrying purge job for user {}: {}", job.getUserId(), ex.getMessage());
            }
        }
    }

    private AccountPurgeJobDocument findOrCreateJob(String userId) {
        return purgeJobRepository.findByUserId(userId).orElseGet(() -> {
            Instant now = Instant.now();
            Map<String, Boolean> initial = new LinkedHashMap<>();
            for (String key : purgeSteps.keySet()) {
                initial.put(key, false);
            }
            AccountPurgeJobDocument doc = AccountPurgeJobDocument.builder()
                    .userId(userId)
                    .completedServices(initial)
                    .status(STATUS_PENDING)
                    .attempts(0)
                    .nextRetryAt(now)
                    .createdAt(now)
                    .updatedAt(now)
                    .build();
            try {
                return purgeJobRepository.save(doc);
            } catch (DuplicateKeyException ex) {
                return purgeJobRepository.findByUserId(userId).orElseThrow(() -> ex);
            }
        });
    }
}
