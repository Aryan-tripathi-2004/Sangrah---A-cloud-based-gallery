package com.example.Auth.application.service.impl;

import com.example.Auth.application.service.interfaces.IAccountPurgeCoordinator;
import com.example.Auth.application.service.interfaces.IUserService;
import com.example.Auth.infrastructure.persistence.document.UserDocument;
import com.example.Auth.infrastructure.persistence.repository.UserRepository;
import com.example.Auth.shared.enums.UserStatus;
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
 * Executes nightly 11:55 PM IST permanent account purge for PENDING_DELETION accounts
 * and reconciles any incomplete durable purge jobs across downstream services.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AccountPurgeScheduler {

    private static final int MAX_BATCHES_PER_TICK = 20;

    private final UserRepository userRepository;
    private final IUserService userService;
    private final IAccountPurgeCoordinator accountPurgeCoordinator;

    @Value("${auth.purge.batch-size:50}")
    private int purgeBatchSize = 50;

    @Scheduled(cron = "${auth.purge.cron:0 55 23 * * *}", zone = "${auth.purge.zone:Asia/Kolkata}")
    public void purgePendingDeletionAccounts() {
        int safeBatchSize = Math.max(1, purgeBatchSize);
        PageRequest pageRequest = PageRequest.of(
                0,
                safeBatchSize,
                Sort.by(Sort.Order.asc("scheduledPurgeAt"), Sort.Order.asc("id")));
        Instant now = Instant.now();

        for (int batch = 0; batch < MAX_BATCHES_PER_TICK; batch++) {
            List<UserDocument> pendingUsers = userRepository
                    .findByStatusAndScheduledPurgeAtLessThanEqual(UserStatus.PENDING_DELETION, now, pageRequest)
                    .getContent();
            if (pendingUsers.isEmpty()) {
                return;
            }
            log.info("[Auth Purge] Executing nightly purge batch {} for {} pending-deletion account(s)",
                    batch + 1, pendingUsers.size());
            for (UserDocument user : pendingUsers) {
                try {
                    userService.deleteUser(user.getId(), true);
                } catch (Exception ex) {
                    log.error("[Auth Purge] Failed purging pending account {}: {}", user.getId(), ex.getMessage());
                }
            }
            if (pendingUsers.size() < safeBatchSize) {
                return;
            }
        }
    }

    @Scheduled(cron = "${auth.purge.retry-cron:0 */1 * * * *}")
    public void retryIncompletePurgeJobs() {
        accountPurgeCoordinator.retryPendingPurgeJobs();
    }
}
