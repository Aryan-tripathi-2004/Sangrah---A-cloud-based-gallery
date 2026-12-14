package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.api.dto.response.dashboard.BillingDashboardResponse;
import com.example.Billing.application.service.interfaces.IBillingCycleResolver;
import com.example.Billing.application.service.interfaces.IBillingDashboardService;
import com.example.Billing.application.service.interfaces.ICsvExportService;
import com.example.Billing.application.service.interfaces.IEventCostAggregator;
import com.example.Billing.application.service.interfaces.ITimeTrendCalculator;
import com.example.Billing.infrastructure.client.MediaServiceClient;
import com.example.Billing.infrastructure.client.UserIntegrationService;
import com.example.Billing.infrastructure.client.dto.EventInternalDetailDTO;
import com.example.Billing.infrastructure.client.dto.CategorySummaryDTO;
import com.example.Billing.infrastructure.client.dto.MediaTypeSummaryDTO;
import com.example.Billing.infrastructure.mapper.BillingDashboardMapper;
import com.example.Billing.infrastructure.persistence.document.InvoiceDocument;
import com.example.Billing.infrastructure.persistence.repository.InvoiceRepository;
import com.example.Billing.shared.enums.ClassificationTag;
import com.example.Billing.shared.enums.MediaDomain;
import com.example.Billing.shared.exception.UpstreamServiceException;
import com.example.Billing.shared.util.AsyncCompletionUtils;
import com.example.Billing.shared.util.BillingCalculator;
import com.example.Billing.shared.util.PaginationUtils;
import com.example.Billing.shared.util.PeriodLedgerFilter;
import feign.FeignException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

@Slf4j
@Service
public class BillingDashboardServiceImpl implements IBillingDashboardService {

    private static final DateTimeFormatter PERIOD_LABEL_START = DateTimeFormatter.ofPattern("MMM d");
    private static final DateTimeFormatter PERIOD_LABEL_END = DateTimeFormatter.ofPattern("MMM d, yyyy");

    private final MediaServiceClient mediaServiceClient;
    private final InvoiceRepository invoiceRepository;
    private final BillingCalculator calculator;
    private final UserIntegrationService userIntegrationService;
    private final IEventCostAggregator eventCostAggregator;
    private final ITimeTrendCalculator timeTrendCalculator;
    private final IBillingCycleResolver billingCycleResolver;
    private final ICsvExportService csvExportService;
    private final BillingDashboardMapper dashboardMapper;
    private final Executor billingTaskExecutor;

    public BillingDashboardServiceImpl(
            MediaServiceClient mediaServiceClient,
            InvoiceRepository invoiceRepository,
            BillingCalculator calculator,
            UserIntegrationService userIntegrationService,
            IEventCostAggregator eventCostAggregator,
            ITimeTrendCalculator timeTrendCalculator,
            IBillingCycleResolver billingCycleResolver,
            ICsvExportService csvExportService,
            BillingDashboardMapper dashboardMapper,
            @Qualifier("billingTaskExecutor") Executor billingTaskExecutor) {
        this.mediaServiceClient = mediaServiceClient;
        this.invoiceRepository = invoiceRepository;
        this.calculator = calculator;
        this.userIntegrationService = userIntegrationService;
        this.eventCostAggregator = eventCostAggregator;
        this.timeTrendCalculator = timeTrendCalculator;
        this.billingCycleResolver = billingCycleResolver;
        this.csvExportService = csvExportService;
        this.dashboardMapper = dashboardMapper;
        this.billingTaskExecutor = billingTaskExecutor;
    }

    @Override
    public BillingDashboardResponse getComprehensiveDashboard(String userId, Instant startDate, Instant endDate) {
        log.info("Generating Comprehensive Billing Dashboard | user: {} | period: {} to {}", userId, startDate, endDate);

        IBillingCycleResolver.BillingPeriod currentPeriod = billingCycleResolver.resolvePeriod(startDate, endDate);
        IBillingCycleResolver.BillingPeriod prevPeriod = billingCycleResolver.resolvePreviousPeriod(currentPeriod);
        Instant periodStart = currentPeriod.startDate();
        Instant periodEnd = currentPeriod.effectiveEndDate();

        CompletableFuture<List<StorageUsageLedgerDTO>> entriesFuture = CompletableFuture.supplyAsync(
                () -> fetchPeriodLedgers(userId, periodStart, periodEnd), billingTaskExecutor);
        CompletableFuture<Page<InvoiceDocument>> prevInvoicesFuture = CompletableFuture.supplyAsync(
                () -> invoiceRepository.findByUserIdOrderByIssuedDateDesc(userId, PageRequest.of(0, 1)), billingTaskExecutor);
        CompletableFuture<List<CategorySummaryDTO>> prevCategoriesFuture = CompletableFuture.supplyAsync(
                () -> fetchPreviousCategorySummarySafely(userId, prevPeriod.startDate(), prevPeriod.effectiveEndDate()), billingTaskExecutor);
        CompletableFuture<List<BillingDashboardResponse.DomainBreakdownItemDTO>> domainFuture = CompletableFuture.supplyAsync(
                () -> buildDomainBreakdownFromAggregations(userId, periodStart, periodEnd), billingTaskExecutor);
        CompletableFuture<BillingDashboardResponse.MediaTypeBreakdownDTO> mediaTypeFuture = CompletableFuture.supplyAsync(
                () -> buildMediaTypeBreakdownFromAggregations(userId, periodStart, periodEnd), billingTaskExecutor);
        CompletableFuture<List<EventInternalDetailDTO>> userEventsFuture = CompletableFuture.supplyAsync(
                () -> eventCostAggregator.fetchUserEvents(userId), billingTaskExecutor);

        List<StorageUsageLedgerDTO> entries = AsyncCompletionUtils.joinUnchecked(entriesFuture);
        Page<InvoiceDocument> pastInvoicesPage = AsyncCompletionUtils.joinUnchecked(prevInvoicesFuture);
        List<CategorySummaryDTO> prevCategories = AsyncCompletionUtils.joinUnchecked(prevCategoriesFuture);
        List<BillingDashboardResponse.DomainBreakdownItemDTO> domainBreakdown = AsyncCompletionUtils.joinUnchecked(domainFuture);
        BillingDashboardResponse.MediaTypeBreakdownDTO mediaTypeBreakdown = AsyncCompletionUtils.joinUnchecked(mediaTypeFuture);
        List<EventInternalDetailDTO> userEvents = AsyncCompletionUtils.joinUnchecked(userEventsFuture);

        List<StorageUsageLedgerDTO> periodUploads =
                PeriodLedgerFilter.filterUploadedInPeriod(entries, periodStart, periodEnd);
        List<StorageUsageLedgerDTO> currentlyActive = periodUploads.stream()
                .filter(doc -> PeriodLedgerFilter.isActiveAsOfPeriodEnd(doc, periodStart, periodEnd))
                .toList();

        long activeStorageBytes = currentlyActive.stream()
                .mapToLong(doc -> doc.sizeBytes() != null ? doc.sizeBytes() : 0L)
                .sum();
        int activeFileCount = currentlyActive.size();

        BigDecimal totalGbDays = calculatePeriodGbDays(periodUploads, periodStart, periodEnd);
        BigDecimal currentBillAccrued = calculator.calculateCost(totalGbDays);
        long daysBetween = Math.max(1L, ChronoUnit.DAYS.between(periodStart, periodEnd) + 1L);
        BigDecimal dailyStorageCost = calculator.calculateDailyCost(activeStorageBytes);
        BigDecimal projectedBillEOM = calculator.projectMonthlyTotal(totalGbDays, (int) daysBetween);
        if (projectedBillEOM.compareTo(currentBillAccrued) < 0) {
            projectedBillEOM = currentBillAccrued;
        }

        BillingDashboardResponse.PreviousCycleDTO previousCycle =
                buildPreviousCycle(prevPeriod, currentBillAccrued, pastInvoicesPage, prevCategories);

        BillingDashboardResponse.StorageSummaryDTO summaryDTO = BillingDashboardResponse.StorageSummaryDTO.builder()
                .currentBillAccrued(currentBillAccrued)
                .accruedChangePctVsLastCycle(previousCycle.changePct())
                .projectedBillEOM(projectedBillEOM)
                .activeStorageBytes(activeStorageBytes)
                .activeFileCount(activeFileCount)
                .dailyStorageCost(dailyStorageCost)
                .build();

        ITimeTrendCalculator.TrendSummary trendSummary = timeTrendCalculator.calculateTrend(
                entries, periodStart, periodEnd, ITimeTrendCalculator.SamplingMode.OVERVIEW_DAILY_OR_MONTHLY);
        List<BillingDashboardResponse.TimeTrendPointDTO> trendPoints =
                dashboardMapper.toTimeTrendPointList(trendSummary.points());

        Map<String, UserIntegrationService.UserProfileDTO> requestProfiles = new ConcurrentHashMap<>();
        List<BillingDashboardResponse.EventBillingItemDTO> eventBreakdown =
                eventCostAggregator.aggregateEventBreakdown(
                        userId, entries, userEvents, periodStart, periodEnd, requestProfiles);

        BillingDashboardResponse.BillingSummaryRailDTO billingRail = BillingDashboardResponse.BillingSummaryRailDTO.builder()
                .storageRate(calculator.getStorageRatePerGbDay())
                .billableUsageGbDays(totalGbDays.setScale(2, RoundingMode.HALF_UP))
                .accruedCharges(currentBillAccrued)
                .estimatedEomTotal(projectedBillEOM)
                .currency(calculator.getCurrency())
                .currencySymbol(calculator.getCurrencySymbol())
                .build();

        List<BillingDashboardResponse.RecentActivityItemDTO> recentActivities =
                buildRecentActivities(entries, periodStart, periodEnd, requestProfiles);

        return BillingDashboardResponse.builder()
                .summary(summaryDTO)
                .trend(trendPoints)
                .storageBreakdown(domainBreakdown)
                .mediaTypeBreakdown(mediaTypeBreakdown)
                .eventBreakdown(eventBreakdown)
                .billingRail(billingRail)
                .previousCycle(previousCycle)
                .recentActivities(recentActivities)
                .build();
    }

    @Override
    public byte[] exportCsv(String userId, Instant startDate, Instant endDate) {
        BillingDashboardResponse dashboard = getComprehensiveDashboard(userId, startDate, endDate);
        return csvExportService.exportBillingDashboardCsv(userId, dashboard);
    }

    @Override
    public ResponseEntity<byte[]> exportCsvResponse(String userId, Instant startDate, Instant endDate) {
        byte[] bytes = exportCsv(userId, startDate, endDate);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"sangrah_billing_report.csv\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(bytes);
    }

    @Override
    public Page<BillingDashboardResponse.EventBillingItemDTO> getEventBreakdown(
            String userId, Instant startDate, Instant endDate, String search, Pageable pageable) {
        IBillingCycleResolver.BillingPeriod period = billingCycleResolver.resolvePeriod(startDate, endDate);
        List<StorageUsageLedgerDTO> entries = fetchPeriodLedgers(userId, period.startDate(), period.effectiveEndDate());

        List<BillingDashboardResponse.EventBillingItemDTO> events =
                eventCostAggregator.aggregateEventBreakdown(
                        userId, entries, period.startDate(), period.effectiveEndDate(), new HashMap<>());
        if (search != null && !search.isBlank()) {
            String query = search.toLowerCase(Locale.ROOT).trim();
            events = events.stream()
                    .filter(ev -> ev.eventName() != null && ev.eventName().toLowerCase(Locale.ROOT).contains(query))
                    .toList();
        }
        return PaginationUtils.toPage(events, pageable, 15, PaginationUtils.MAX_PAGE_SIZE);
    }

    @Override
    public Page<BillingDashboardResponse.EventContributorDTO> getEventContributors(
            String userId, String eventId, Instant startDate, Instant endDate, Pageable pageable) {
        IBillingCycleResolver.BillingPeriod period = billingCycleResolver.resolvePeriod(startDate, endDate);
        List<StorageUsageLedgerDTO> entries = fetchPeriodLedgers(userId, period.startDate(), period.effectiveEndDate());

        List<BillingDashboardResponse.EventContributorDTO> contributors =
                eventCostAggregator.aggregateEventContributors(
                        userId, eventId, entries, period.startDate(), period.effectiveEndDate(), new HashMap<>());
        return PaginationUtils.toPage(contributors, pageable, 15, PaginationUtils.MAX_PAGE_SIZE);
    }

    private BigDecimal calculatePeriodGbDays(List<StorageUsageLedgerDTO> entries, Instant periodStart, Instant periodEnd) {
        double total = 0.0;
        for (StorageUsageLedgerDTO doc : entries) {
            total += billingCycleResolver.calculateClampedGbDays(
                    doc.sizeBytes(), doc.startAt(), doc.endAt(), periodStart, periodEnd);
        }
        return BigDecimal.valueOf(total).setScale(6, RoundingMode.HALF_UP);
    }

    private BillingDashboardResponse.PreviousCycleDTO buildPreviousCycle(
            IBillingCycleResolver.BillingPeriod prevPeriod,
            BigDecimal currentBillAccrued,
            Page<InvoiceDocument> pastInvoicesPage,
            List<CategorySummaryDTO> prevCategories) {

        long previousStorageBytes = prevCategories.stream().mapToLong(CategorySummaryDTO::safeTotalBytes).sum();
        int previousFileCount = prevCategories.stream().mapToInt(CategorySummaryDTO::safeFileCount).sum();
        double prevTotalByteDays = prevCategories.stream().mapToDouble(CategorySummaryDTO::safeTotalByteDays).sum();

        BigDecimal previousCycleAmount = calculator.calculateCost(byteDaysToGbDays(prevTotalByteDays));
        String prevPeriodLabel = formatPeriodRange(prevPeriod.startDate(), prevPeriod.effectiveEndDate());

        if (pastInvoicesPage != null && pastInvoicesPage.hasContent()) {
            InvoiceDocument prevInv = pastInvoicesPage.getContent().get(0);
            if (prevInv.getCharges() != null && prevInv.getCharges().getTotalAmount() != null) {
                previousCycleAmount = prevInv.getCharges().getTotalAmount();
            }
            if (prevInv.getBillingPeriod() != null
                    && prevInv.getBillingPeriod().getStartDate() != null
                    && prevInv.getBillingPeriod().getEndDate() != null) {
                prevPeriodLabel = formatPeriodRange(
                        prevInv.getBillingPeriod().getStartDate(), prevInv.getBillingPeriod().getEndDate());
            }
        }

        BigDecimal accruedChangePct = BigDecimal.ZERO;
        if (previousCycleAmount.compareTo(BigDecimal.ZERO) > 0) {
            accruedChangePct = currentBillAccrued.subtract(previousCycleAmount)
                    .divide(previousCycleAmount, 4, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(1, RoundingMode.HALF_UP);
        } else if (currentBillAccrued.compareTo(BigDecimal.ZERO) > 0) {
            accruedChangePct = new BigDecimal("100.0");
        }

        return BillingDashboardResponse.PreviousCycleDTO.builder()
                .amount(previousCycleAmount)
                .changePct(accruedChangePct)
                .storageBytes(previousStorageBytes)
                .fileCount(previousFileCount)
                .periodLabel(prevPeriodLabel)
                .build();
    }

    private List<BillingDashboardResponse.DomainBreakdownItemDTO> buildDomainBreakdownFromAggregations(
            String userId, Instant periodStart, Instant periodEnd) {

        Map<String, CategorySummaryDTO> byCategory = new HashMap<>();
        try {
            List<CategorySummaryDTO> rows = mediaServiceClient.aggregateCategories(userId, periodStart, periodEnd, true);
            if (rows != null) {
                for (CategorySummaryDTO row : rows) {
                    if (row.category() != null) {
                        byCategory.put(row.category(), row);
                    }
                }
            }
        } catch (FeignException.NotFound ex) {
            log.debug("No category aggregation entries found for user {}", userId);
        } catch (Exception ex) {
            log.error("Failed to fetch MongoDB category aggregation from MediaService for user {}: {}",
                    userId, ex.getMessage(), ex);
            throw new UpstreamServiceException("MediaService unavailable during category breakdown aggregation", ex);
        }

        CategorySummaryDTO gallery = byCategory.get("GALLERY");
        CategorySummaryDTO events = byCategory.get("EVENTS");
        CategorySummaryDTO profile = byCategory.containsKey("PROFILE_PICTURES")
                ? byCategory.get("PROFILE_PICTURES")
                : byCategory.get("PROFILE_PICTURE");

        long galleryBytes = gallery != null ? gallery.safeTotalBytes() : 0L;
        long eventsBytes = events != null ? events.safeTotalBytes() : 0L;
        long profileBytes = profile != null ? profile.safeTotalBytes() : 0L;
        BigDecimal totalBd = BigDecimal.valueOf(Math.max(1L, galleryBytes + eventsBytes + profileBytes));

        long coversBytes = events != null ? events.safeCoversBytes() : 0L;
        int coversCount = events != null ? events.safeCoversCount() : 0;
        double coversByteDays = events != null ? events.safeCoversByteDays() : 0.0;

        return List.of(
                dashboardMapper.toDomainBreakdownItemDTO(
                        "GALLERY", "Gallery", galleryBytes,
                        percent(galleryBytes, totalBd),
                        calculator.calculateCost(byteDaysToGbDays(gallery != null ? gallery.safeTotalByteDays() : 0.0)),
                        gallery != null ? gallery.safeFileCount() : 0,
                        0L, BigDecimal.ZERO, 0),
                dashboardMapper.toDomainBreakdownItemDTO(
                        "EVENTS", "Events", eventsBytes,
                        percent(eventsBytes, totalBd),
                        calculator.calculateCost(byteDaysToGbDays(events != null ? events.safeTotalByteDays() : 0.0)),
                        events != null ? events.safeFileCount() : 0,
                        coversBytes,
                        calculator.calculateCost(byteDaysToGbDays(coversByteDays)),
                        coversCount),
                dashboardMapper.toDomainBreakdownItemDTO(
                        "PROFILE_PICTURES", "Profile Pictures", profileBytes,
                        percent(profileBytes, totalBd),
                        calculator.calculateCost(byteDaysToGbDays(profile != null ? profile.safeTotalByteDays() : 0.0)),
                        profile != null ? profile.safeFileCount() : 0,
                        0L, BigDecimal.ZERO, 0)
        );
    }

    private BillingDashboardResponse.MediaTypeBreakdownDTO buildMediaTypeBreakdownFromAggregations(
            String userId, Instant periodStart, Instant periodEnd) {

        Map<String, MediaTypeSummaryDTO> byType = new HashMap<>();
        try {
            List<MediaTypeSummaryDTO> rows = mediaServiceClient.aggregateMediaTypes(userId, periodStart, periodEnd, true);
            if (rows != null) {
                for (MediaTypeSummaryDTO row : rows) {
                    if (row.mediaType() != null) {
                        byType.put(row.mediaType(), row);
                    }
                }
            }
        } catch (FeignException.NotFound ex) {
            log.debug("No media-type aggregation entries found for user {}", userId);
        } catch (Exception ex) {
            log.error("Failed to fetch MongoDB media-type aggregation from MediaService for user {}: {}",
                    userId, ex.getMessage(), ex);
            throw new UpstreamServiceException("MediaService unavailable during media-type breakdown aggregation", ex);
        }

        MediaTypeSummaryDTO images = byType.get("IMAGE");
        MediaTypeSummaryDTO videos = byType.get("VIDEO");

        long imagesBytes = images != null ? images.safeTotalBytes() : 0L;
        int imagesCount = images != null ? images.safeFileCount() : 0;
        long videosBytes = videos != null ? videos.safeTotalBytes() : 0L;
        int videosCount = videos != null ? videos.safeFileCount() : 0;

        BigDecimal totalBd = BigDecimal.valueOf(Math.max(1L, imagesBytes + videosBytes));
        return BillingDashboardResponse.MediaTypeBreakdownDTO.builder()
                .imagesBytes(imagesBytes)
                .imagesPercentage(percent(imagesBytes, totalBd))
                .imagesCost(calculator.calculateCost(byteDaysToGbDays(images != null ? images.safeTotalByteDays() : 0.0)))
                .imagesCount(imagesCount)
                .videosBytes(videosBytes)
                .videosPercentage(percent(videosBytes, totalBd))
                .videosCost(calculator.calculateCost(byteDaysToGbDays(videos != null ? videos.safeTotalByteDays() : 0.0)))
                .videosCount(videosCount)
                .build();
    }

    private List<BillingDashboardResponse.RecentActivityItemDTO> buildRecentActivities(
            List<StorageUsageLedgerDTO> entries,
            Instant periodStart,
            Instant periodEnd,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles) {

        record ActivityCandidate(StorageUsageLedgerDTO doc, String action, long signedSize, Instant timestamp) {}

        List<ActivityCandidate> candidates = new ArrayList<>();
        for (StorageUsageLedgerDTO doc : entries) {
            long size = doc.sizeBytes() != null ? doc.sizeBytes() : 0L;
            Instant uploadAt = PeriodLedgerFilter.effectiveUploadAt(doc);
            if (PeriodLedgerFilter.isWithinPeriod(uploadAt, periodStart, periodEnd)) {
                boolean isCover = doc.classificationTag() == ClassificationTag.EVENT_COVER
                        || doc.domain() == MediaDomain.EVENT_COVER;
                candidates.add(new ActivityCandidate(doc, isCover ? "COVER_UPLOADED" : "UPLOAD", size, uploadAt));
            }
            if (PeriodLedgerFilter.isWithinPeriod(doc.endAt(), periodStart, periodEnd)) {
                candidates.add(new ActivityCandidate(doc, "DELETE", -size, doc.endAt()));
            }
        }

        return candidates.stream()
                .sorted(Comparator.comparing(ActivityCandidate::timestamp, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(5)
                .map(c -> {
                    String category = normalizeCategoryName(c.doc().domain());
                    UserIntegrationService.UserProfileDTO actorProfile =
                            userIntegrationService.resolveUser(c.doc().uploaderUserId(), c.doc().uploaderName(), requestProfiles);
                    return dashboardMapper.toRecentActivityItemDTO(
                            c.doc(), actorProfile, c.action(), category, c.signedSize(), c.timestamp());
                })
                .toList();
    }

    private String normalizeCategoryName(MediaDomain domain) {
        if (domain == null) {
            return "GALLERY";
        }
        if (domain.isProfilePicture()) {
            return "PROFILE_PICTURES";
        }
        if (domain.isEventDomain()) {
            return "EVENTS";
        }
        return domain.name();
    }

    private String formatPeriodRange(Instant start, Instant end) {
        LocalDate ps = start.atZone(ZoneId.of("UTC")).toLocalDate();
        LocalDate pe = end.atZone(ZoneId.of("UTC")).toLocalDate();
        return ps.format(PERIOD_LABEL_START) + " – " + pe.format(PERIOD_LABEL_END);
    }

    private BigDecimal byteDaysToGbDays(double byteDays) {
        return BigDecimal.valueOf(byteDays).divide(BigDecimal.valueOf(BillingCalculator.BYTES_PER_GB), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal percent(long part, BigDecimal totalBd) {
        return BigDecimal.valueOf(part).multiply(BigDecimal.valueOf(100)).divide(totalBd, 1, RoundingMode.HALF_UP);
    }

    private List<StorageUsageLedgerDTO> fetchPeriodLedgers(String userId, Instant periodStart, Instant periodEnd) {
        try {
            List<StorageUsageLedgerDTO> result = mediaServiceClient.getAllUserStorageLedger(userId, periodStart, periodEnd, true);
            return result != null ? result : Collections.emptyList();
        } catch (Exception e) {
            log.error("Failed to fetch storage ledger from MediaService for user {}: {}", userId, e.getMessage(), e);
            throw new UpstreamServiceException("Unable to retrieve storage usage from MediaService", e);
        }
    }

    private List<CategorySummaryDTO> fetchPreviousCategorySummarySafely(
            String userId, Instant prevStart, Instant prevEnd) {
        try {
            List<CategorySummaryDTO> rows = mediaServiceClient.aggregateCategories(userId, prevStart, prevEnd, true);
            return rows != null ? rows : Collections.emptyList();
        } catch (Exception ex) {
            log.warn("Unable to retrieve previous cycle category summary for user {}: {}", userId, ex.getMessage());
            return Collections.emptyList();
        }
    }
}
