package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.CostEstimateDTO;
import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.application.service.interfaces.IBillingCycleResolver;
import com.example.Billing.application.service.interfaces.ICostEstimationService;
import com.example.Billing.infrastructure.client.MediaServiceClient;
import com.example.Billing.shared.enums.MediaType;
import com.example.Billing.shared.exception.UpstreamServiceException;
import com.example.Billing.shared.util.BillingCalculator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class CostEstimationServiceImpl implements ICostEstimationService {

    private final MediaServiceClient mediaServiceClient;
    private final BillingCalculator calculator;
    private final IBillingCycleResolver billingCycleResolver;

    @Override
    public CostEstimateDTO estimateCurrentMonthCost(String userId) {
        log.info("Estimating current month cost for user: {}", userId);

        IBillingCycleResolver.BillingPeriod period = billingCycleResolver.resolvePeriod(null, null);
        Instant monthStart = period.startDate();
        Instant now = period.effectiveEndDate();

        BillingCostDetails details = calculateCostForPeriod(userId, monthStart, now);

        long daysElapsedCount = Math.max(1L, Duration.between(monthStart, now).toDays() + 1L);
        int daysElapsed = (int) daysElapsedCount;
        int daysInMonth = YearMonth.from(now.atZone(ZoneOffset.UTC)).lengthOfMonth();

        BigDecimal costPerDay = details.totalCost()
                .divide(BigDecimal.valueOf(daysElapsed), 4, RoundingMode.HALF_UP);
        BigDecimal projectedMonthlyTotal = costPerDay
                .multiply(BigDecimal.valueOf(daysInMonth))
                .setScale(2, RoundingMode.HALF_UP);

        return CostEstimateDTO.builder()
                .currentMonthData(CostEstimateDTO.CurrentMonthDataDTO.builder()
                        .startDate(monthStart)
                        .daysElapsed(daysElapsed)
                        .estimatedGBDays(details.totalGBDays())
                        .estimatedCost(details.totalCost())
                        .projectedMonthlyTotal(projectedMonthlyTotal)
                        .build())
                .storageBreakdown(CostEstimateDTO.StorageBreakdownDTO.builder()
                        .images(CostEstimateDTO.StorageBreakdownDTO.StorageTypeDTO.builder()
                                .gbDays(details.imageGBDays())
                                .cost(details.imageCost())
                                .build())
                        .videos(CostEstimateDTO.StorageBreakdownDTO.StorageTypeDTO.builder()
                                .gbDays(details.videoGBDays())
                                .cost(details.videoCost())
                                .build())
                        .build())
                .costPerDay(costPerDay)
                .ratePerGBDay(calculator.getStorageRatePerGbDay())
                .currency(calculator.getCurrency())
                .currencySymbol(calculator.getCurrencySymbol())
                .build();
    }

    @Override
    public BillingCostDetails calculateCostForPeriod(String userId, Instant startDate, Instant endDate) {
        IBillingCycleResolver.BillingPeriod period = billingCycleResolver.resolvePeriod(startDate, endDate);
        Instant clampedStart = period.startDate();
        Instant clampedEnd = period.effectiveEndDate();

        List<StorageUsageLedgerDTO> entries;
        try {
            List<StorageUsageLedgerDTO> raw = mediaServiceClient.getAllUserStorageLedger(userId, clampedStart, clampedEnd);
            entries = raw != null ? raw : Collections.emptyList();
        } catch (Exception ex) {
            log.error("Failed to fetch ledger entries for cost calculation (userId={}): {}", userId, ex.getMessage(), ex);
            throw new UpstreamServiceException("MediaService unavailable during cost calculation", ex);
        }

        double imageGbDaysRaw = 0.0;
        double videoGbDaysRaw = 0.0;
        for (StorageUsageLedgerDTO entry : entries) {
            double clamped = billingCycleResolver.calculateClampedGbDays(
                    entry.sizeBytes(), entry.startAt(), entry.endAt(), clampedStart, clampedEnd);
            if (clamped <= 0.0) {
                continue;
            }
            if (entry.mediaType() == MediaType.VIDEO) {
                videoGbDaysRaw += clamped;
            } else {
                imageGbDaysRaw += clamped;
            }
        }

        BigDecimal imageGBDays = BigDecimal.valueOf(imageGbDaysRaw).setScale(4, RoundingMode.HALF_UP);
        BigDecimal videoGBDays = BigDecimal.valueOf(videoGbDaysRaw).setScale(4, RoundingMode.HALF_UP);
        BigDecimal totalGBDays = imageGBDays.add(videoGBDays).setScale(4, RoundingMode.HALF_UP);

        BigDecimal imageCost = calculator.calculateCost(imageGBDays);
        BigDecimal videoCost = calculator.calculateCost(videoGBDays);
        BigDecimal totalCost = imageCost.add(videoCost).setScale(2, RoundingMode.HALF_UP);

        return BillingCostDetails.builder()
                .imageGBDays(imageGBDays)
                .imageCost(imageCost)
                .videoGBDays(videoGBDays)
                .videoCost(videoCost)
                .totalGBDays(totalGBDays)
                .totalCost(totalCost)
                .fileCount(entries.size())
                .build();
    }
}
