package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.api.dto.response.analytics.UsageAnalyticsResponse;
import com.example.Billing.api.dto.response.dashboard.BillingDashboardResponse;
import com.example.Billing.infrastructure.client.UserIntegrationService;
import com.example.Billing.infrastructure.client.dto.EventInternalDetailDTO;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared domain service aggregating event metadata, period-clamped cost breakdowns,
 * folder groupings, and contributor attributions from media ledgers and EventService.
 */
public interface IEventCostAggregator {

    record EventMetadata(
            String eventId,
            String title,
            String visibility,
            String coverImageId,
            Instant createdAt,
            Instant deletedAt,
            Set<String> mediaIds
    ) {}

    record EventCatalog(
            Map<String, EventMetadata> eventsById,
            Set<String> allCoverIds,
            Map<String, List<StorageUsageLedgerDTO>> groupedEntries
    ) {}

    EventCatalog buildEventCatalog(String userId, List<StorageUsageLedgerDTO> entries);

    List<EventInternalDetailDTO> fetchUserEvents(String userId);

    List<BillingDashboardResponse.EventBillingItemDTO> aggregateEventBreakdown(
            String userId,
            List<StorageUsageLedgerDTO> entries,
            Instant periodStart,
            Instant effectivePeriodEnd,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles
    );

    List<BillingDashboardResponse.EventBillingItemDTO> aggregateEventBreakdown(
            String userId,
            List<StorageUsageLedgerDTO> entries,
            List<EventInternalDetailDTO> preFetchedEvents,
            Instant periodStart,
            Instant effectivePeriodEnd,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles
    );

    List<BillingDashboardResponse.EventContributorDTO> aggregateEventContributors(
            String userId,
            String eventId,
            List<StorageUsageLedgerDTO> entries,
            Instant periodStart,
            Instant effectivePeriodEnd,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles
    );

    List<UsageAnalyticsResponse.ContributorUsageDTO> aggregateGlobalContributors(
            List<StorageUsageLedgerDTO> entries,
            Instant periodStart,
            Instant effectivePeriodEnd,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles
    );
}
