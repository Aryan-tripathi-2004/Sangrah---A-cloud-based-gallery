package com.example.Billing.infrastructure.mapper;

import com.example.Billing.api.dto.response.InvoiceDTO;
import com.example.Billing.infrastructure.persistence.document.InvoiceDocument;
import com.example.Billing.shared.util.BillingCalculator;
import org.mapstruct.Context;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface InvoiceMapper {

    @Mapping(target = "currency", expression = "java(resolveCurrency(document, calculator))")
    @Mapping(target = "currencySymbol", expression = "java(resolveCurrencySymbol(document, calculator))")
    InvoiceDTO toDTO(InvoiceDocument document, @Context BillingCalculator calculator);

    @Mapping(target = "currency", expression = "java(resolveChargesCurrency(charges, calculator))")
    InvoiceDTO.ChargesDTO toChargesDTO(InvoiceDocument.Charges charges, @Context BillingCalculator calculator);

    default String resolveCurrency(InvoiceDocument document, BillingCalculator calculator) {
        if (document != null && document.getCharges() != null
                && document.getCharges().getCurrency() != null
                && !document.getCharges().getCurrency().isBlank()) {
            return document.getCharges().getCurrency();
        }
        return calculator.getCurrency();
    }

    default String resolveCurrencySymbol(InvoiceDocument document, BillingCalculator calculator) {
        String resolved = resolveCurrency(document, calculator);
        return "USD".equalsIgnoreCase(resolved) ? "$" : calculator.getCurrencySymbol();
    }

    default String resolveChargesCurrency(InvoiceDocument.Charges charges, BillingCalculator calculator) {
        if (charges != null && charges.getCurrency() != null && !charges.getCurrency().isBlank()) {
            return charges.getCurrency();
        }
        return calculator.getCurrency();
    }
}
