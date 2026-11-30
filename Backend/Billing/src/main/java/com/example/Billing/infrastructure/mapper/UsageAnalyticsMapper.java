package com.example.Billing.infrastructure.mapper;

import com.example.Billing.api.dto.response.analytics.UsageAnalyticsResponse;
import com.example.Billing.application.service.interfaces.ITimeTrendCalculator;
import org.mapstruct.Builder;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

import java.math.BigDecimal;
import java.util.List;

@Mapper(
        componentModel = MappingConstants.ComponentModel.SPRING,
        injectionStrategy = InjectionStrategy.CONSTRUCTOR,
        builder = @Builder(disableBuilder = true)
)
public interface UsageAnalyticsMapper {

    @Mapping(target = "date", source = "shortDate")
    @Mapping(target = "activeStorageBytes", source = "cumulativeActiveStorageBytes")
    @Mapping(target = "estimatedCost", source = "estimatedDailyCost")
    UsageAnalyticsResponse.AnalyticsTrendPointDTO toAnalyticsTrendPointDTO(ITimeTrendCalculator.TrendPoint point);

    List<UsageAnalyticsResponse.AnalyticsTrendPointDTO> toAnalyticsTrendPointList(List<ITimeTrendCalculator.TrendPoint> points);

    UsageAnalyticsResponse.UsageByMediaTypeDTO toUsageByMediaTypeDTO(
            Long videosBytes,
            BigDecimal videosPercentage,
            Long imagesBytes,
            BigDecimal imagesPercentage
    );
}
