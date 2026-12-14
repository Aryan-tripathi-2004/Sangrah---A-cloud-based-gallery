package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.InvoiceDTO;
import com.example.Billing.api.dto.response.InvoiceGenerationResultResponse;
import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.application.service.interfaces.IBillingService;
import com.example.Billing.application.service.interfaces.IInvoiceGenerationService;
import com.example.Billing.application.service.interfaces.ISequenceGeneratorService;
import com.example.Billing.infrastructure.client.MediaServiceClient;
import com.example.Billing.infrastructure.client.dto.SpringPageDTO;
import com.example.Billing.infrastructure.event.InvoiceCreatedEvent;
import com.example.Billing.shared.exception.ForbiddenOperationException;
import com.example.Billing.shared.exception.UpstreamServiceException;
import com.example.Billing.shared.util.BillingCalculator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;

/**
 * Generates monthly and test current-month invoices across users with storage ledger activity.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class InvoiceGenerationServiceImpl implements IInvoiceGenerationService {

    private static final int LEDGER_PAGE_SIZE = 500;

    private final MediaServiceClient mediaServiceClient;
    private final IBillingService billingService;
    private final BillingCalculator billingCalculator;
    private final ApplicationEventPublisher eventPublisher;
    private final ISequenceGeneratorService sequenceGeneratorService;

    @Scheduled(cron = "${billing.monthly-invoice.cron:0 0 1 1 * *}", zone = "${billing.monthly-invoice.zone:UTC}")
    public void generateMonthlyInvoices() {
        log.info("Starting monthly invoice generation job");
        try {
            InvoiceGenerationResultResponse result = processMonthlyInvoiceGeneration();
            log.info("Monthly invoice generation complete: {} generated, {} failed",
                    result.generatedCount(), result.failureCount());
        } catch (Exception e) {
            log.error("Fatal error in monthly invoice generation job", e);
        }
    }

    @Override
    public InvoiceGenerationResultResponse processMonthlyInvoiceGeneration() {
        Instant[] monthRange = billingCalculator.getPreviousMonthRange();
        return generateInvoicesForRange(monthRange[0], monthRange[1]);
    }

    @Override
    public InvoiceGenerationResultResponse processCurrentMonthInvoiceGeneration() {
        ZoneId zone = billingCalculator.getBillingZone();
        LocalDate today = LocalDate.now(zone);
        YearMonth currentYearMonth = YearMonth.from(today);
        Instant startOfMonth = currentYearMonth.atDay(1).atStartOfDay(zone).toInstant();
        Instant now = Instant.now();
        return generateInvoicesForRange(startOfMonth, now);
    }

    @Override
    public InvoiceGenerationResultResponse triggerMonthlyInvoiceGenerationForAdmin(String role) {
        verifyAdminAccess(role);
        return processMonthlyInvoiceGeneration();
    }

    @Override
    public InvoiceGenerationResultResponse triggerCurrentMonthInvoiceGenerationForAdmin(String role) {
        verifyAdminAccess(role);
        return processCurrentMonthInvoiceGeneration();
    }

    private InvoiceGenerationResultResponse generateInvoicesForRange(Instant startDate, Instant endDate) {
        log.info("Generating invoices for period: {} to {}", startDate, endDate);
        Set<String> userIds = fetchUserIdsWithStorageUsage(startDate, endDate);
        int generatedCount = 0;
        int failureCount = 0;
        for (String userId : userIds) {
            try {
                generateInvoiceForUser(userId, startDate, endDate);
                generatedCount++;
            } catch (Exception e) {
                log.error("Failed to generate invoice for user {}: {}", userId, e.getMessage(), e);
                failureCount++;
            }
        }
        return new InvoiceGenerationResultResponse(Instant.now(), generatedCount, failureCount, startDate, endDate);
    }

    private void verifyAdminAccess(String role) {
        if (role == null || (!role.equalsIgnoreCase("ROLE_ADMIN") && !role.equalsIgnoreCase("ADMIN"))) {
            throw new ForbiddenOperationException("Administrative privileges required to access billing job operations");
        }
    }

    private Set<String> fetchUserIdsWithStorageUsage(Instant startDate, Instant endDate) {
        Set<String> userIds = new HashSet<>();
        int page = 0;
        SpringPageDTO<StorageUsageLedgerDTO> ledgerPage;

        do {
            try {
                ledgerPage = mediaServiceClient.getLedgerEntries(startDate, endDate, page, LEDGER_PAGE_SIZE);
            } catch (Exception e) {
                log.error("Failed to fetch storage ledger page {}: {}", page, e.getMessage(), e);
                throw new UpstreamServiceException("Failed to fetch storage usage ledger from MediaService", e);
            }
            if (ledgerPage != null && !ledgerPage.safeContent().isEmpty()) {
                for (StorageUsageLedgerDTO entry : ledgerPage.safeContent()) {
                    if (entry.userId() != null && !entry.userId().isBlank()) {
                        userIds.add(entry.userId());
                    }
                }
            }
            page++;
        } while (ledgerPage != null && ledgerPage.hasNext());

        return userIds;
    }

    private void generateInvoiceForUser(String userId, Instant startDate, Instant endDate) {
        YearMonth billingMonth = startDate != null
                ? YearMonth.from(startDate.atZone(billingCalculator.getBillingZone()))
                : YearMonth.now(billingCalculator.getBillingZone()).minusMonths(1);
        String invoiceId = billingCalculator.generateInvoiceId(
                (int) sequenceGeneratorService.generateSequence("invoice_sequence"),
                billingMonth);

        InvoiceDTO createdInvoice = billingService.createInvoice(userId, invoiceId, startDate, endDate);
        BigDecimal totalAmount = createdInvoice.charges() != null && createdInvoice.charges().totalAmount() != null
                ? createdInvoice.charges().totalAmount()
                : BigDecimal.ZERO;

        eventPublisher.publishEvent(new InvoiceCreatedEvent(
                this,
                createdInvoice.id(),
                userId,
                createdInvoice.invoiceId(),
                totalAmount
        ));
    }
}
