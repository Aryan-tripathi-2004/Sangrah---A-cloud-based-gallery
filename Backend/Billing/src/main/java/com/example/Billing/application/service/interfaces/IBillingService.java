package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.response.HealthResponse;
import com.example.Billing.api.dto.response.InvoiceDTO;
import com.example.Billing.api.dto.response.PaymentDTO;
import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.api.dto.response.StorageUsageSummaryResponse;
import com.example.Billing.api.dto.response.StripeConfigResponse;
import com.example.Billing.api.dto.response.UserBillingSettingsDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.util.List;

public interface IBillingService {
    InvoiceDTO getInvoice(String userId, String invoiceId);
    byte[] getInvoicePDF(String userId, String invoiceId);
    ResponseEntity<byte[]> getInvoicePDFResponse(String userId, String invoiceId);
    default Page<InvoiceDTO> getInvoiceHistory(String userId, Pageable pageable) {
        return getInvoiceHistory(userId, null, null, pageable);
    }

    Page<InvoiceDTO> getInvoiceHistory(String userId, Instant startDate, Instant endDate, Pageable pageable);

    default Page<PaymentDTO> getPaymentHistory(String userId, Pageable pageable) {
        return getPaymentHistory(userId, null, null, pageable);
    }

    Page<PaymentDTO> getPaymentHistory(String userId, Instant startDate, Instant endDate, Pageable pageable);
    InvoiceDTO createInvoice(String userId, String invoiceId, Instant startDate, Instant endDate);
    InvoiceDTO markInvoiceAsPaid(String userId, String invoiceId);
    UserBillingSettingsDTO getUserSettings(String userId);
    StorageUsageSummaryResponse getStorageUsageSummary(String userId);
    List<StorageUsageLedgerDTO> getStorageUsageDetails(String userId);
    Page<StorageUsageLedgerDTO> getStorageUsageDetails(String userId, Pageable pageable);
    StripeConfigResponse getStripeConfig();
    HealthResponse getHealth();
}
