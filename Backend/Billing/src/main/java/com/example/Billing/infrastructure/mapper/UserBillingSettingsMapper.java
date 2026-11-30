package com.example.Billing.infrastructure.mapper;

import com.example.Billing.api.dto.response.UserBillingSettingsDTO;
import com.example.Billing.infrastructure.persistence.document.UserBillingSettingsDocument;
import com.example.Billing.shared.util.BillingCalculator;
import org.mapstruct.Context;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

import java.math.BigDecimal;

@Mapper(
    componentModel = MappingConstants.ComponentModel.SPRING,
    injectionStrategy = InjectionStrategy.CONSTRUCTOR,
    imports = {BigDecimal.class}
)
public interface UserBillingSettingsMapper {

    @Mapping(target = "autoPayEnabled", expression = "java(document.getPreferences() != null ? document.getPreferences().getAutoPayEnabled() : true)")
    @Mapping(target = "invoiceEmail", expression = "java(document.getPreferences() != null ? document.getPreferences().getInvoiceEmail() : true)")
    @Mapping(
        target = "costAlertThreshold",
        expression = "java(document.getPreferences() != null && document.getPreferences().getCostAlertThreshold() != null ? document.getPreferences().getCostAlertThreshold() : BigDecimal.ZERO)"
    )
    @Mapping(target = "currency", expression = "java(calculator.getCurrency())")
    @Mapping(target = "currencySymbol", expression = "java(calculator.getCurrencySymbol())")
    @Mapping(target = "storageRatePerGbDay", expression = "java(resolveStorageRate(document, calculator))")
    UserBillingSettingsDTO toDTO(UserBillingSettingsDocument document, @Context BillingCalculator calculator);

    default BigDecimal resolveStorageRate(UserBillingSettingsDocument document, BillingCalculator calculator) {
        if (calculator != null && calculator.getStorageRatePerGbDay() != null) {
            return calculator.getStorageRatePerGbDay();
        }
        BigDecimal persisted = document != null ? document.getStorageRatePerGbDay() : null;
        return persisted != null ? persisted : new BigDecimal("0.0333333333");
    }

    UserBillingSettingsDTO.SavedPaymentMethodDTO toPaymentMethodDTO(UserBillingSettingsDocument.SavedPaymentMethod method);
    UserBillingSettingsDocument.SavedPaymentMethod toPaymentMethodDocument(UserBillingSettingsDTO.SavedPaymentMethodDTO dto);
}
