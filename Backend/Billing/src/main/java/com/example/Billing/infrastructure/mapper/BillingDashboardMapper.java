package com.example.Billing.infrastructure.mapper;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.api.dto.response.dashboard.BillingDashboardResponse;
import com.example.Billing.application.service.interfaces.ITimeTrendCalculator;
import com.example.Billing.infrastructure.client.UserIntegrationService;
import org.mapstruct.Builder;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Mapper(
        componentModel = MappingConstants.ComponentModel.SPRING,
        injectionStrategy = InjectionStrategy.CONSTRUCTOR,
        builder = @Builder(disableBuilder = true)
)
public interface BillingDashboardMapper {

    @Mapping(target = "date", source = "fullDate")
    BillingDashboardResponse.TimeTrendPointDTO toTimeTrendPointDTO(ITimeTrendCalculator.TrendPoint point);

    List<BillingDashboardResponse.TimeTrendPointDTO> toTimeTrendPointList(List<ITimeTrendCalculator.TrendPoint> points);

    @Mapping(target = "domain", source = "domain")
    @Mapping(target = "displayName", source = "displayName")
    @Mapping(target = "bytes", source = "bytes")
    @Mapping(target = "percentage", source = "percentage")
    @Mapping(target = "cost", source = "cost")
    @Mapping(target = "fileCount", source = "fileCount")
    @Mapping(target = "coversBytes", source = "coversBytes")
    @Mapping(target = "coversCost", source = "coversCost")
    @Mapping(target = "coversCount", source = "coversCount")
    BillingDashboardResponse.DomainBreakdownItemDTO toDomainBreakdownItemDTO(
            String domain,
            String displayName,
            long bytes,
            BigDecimal percentage,
            BigDecimal cost,
            int fileCount,
            Long coversBytes,
            BigDecimal coversCost,
            Integer coversCount
    );

    @Mapping(target = "id", source = "doc.id")
    @Mapping(target = "action", source = "action")
    @Mapping(target = "fileName", expression = "java(doc.fileName() != null ? doc.fileName() : \"file\")")
    @Mapping(target = "mediaType", expression = "java(doc.mediaType() != null ? doc.mediaType().name() : \"IMAGE\")")
    @Mapping(target = "category", source = "category")
    @Mapping(target = "entityName", source = "doc.entityName")
    @Mapping(target = "role", expression = "java(doc.uploaderRole() != null ? doc.uploaderRole().name() : \"OWNER\")")
    @Mapping(target = "sizeBytes", source = "signedSizeBytes")
    @Mapping(target = "timestamp", source = "timestamp")
    @Mapping(target = "userDisplayName", source = "actorProfile.displayName")
    @Mapping(target = "userAvatarUrl", source = "actorProfile.avatarUrl")
    BillingDashboardResponse.RecentActivityItemDTO toRecentActivityItemDTO(
            StorageUsageLedgerDTO doc,
            UserIntegrationService.UserProfileDTO actorProfile,
            String action,
            String category,
            long signedSizeBytes,
            Instant timestamp
    );
}
