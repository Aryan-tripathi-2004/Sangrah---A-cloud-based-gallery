package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.response.InvoiceDTO;
import com.example.Billing.api.dto.response.PaymentDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;

/**
 * Service contract for managing the lifecycle, persistence, and state transitions of Invoices.
 * Encapsulates invoice creation, PDF retrieval, payment history, and status updates.
 */
public interface IInvoiceLifecycleService {

    /**
     * Retrieves invoice details for a specific user and invoice ID.
     *
     * @param userId user identifier
     * @param invoiceId invoice identifier
     * @return invoice DTO
     */
    InvoiceDTO getInvoice(String userId, String invoiceId);

    /**
     * Retrieves the raw PDF byte content for an invoice, generating it on-demand if missing.
     *
     * @param userId user identifier
     * @param invoiceId invoice identifier
     * @return raw PDF byte array
     */
    byte[] getInvoicePDF(String userId, String invoiceId);

    /**
     * Retrieves paginated invoice history for a user.
     *
     * @param userId user identifier
     * @param pageable pagination parameters
     * @return page of invoice DTOs
     */
    default Page<InvoiceDTO> getInvoiceHistory(String userId, Pageable pageable) {
        return getInvoiceHistory(userId, null, null, pageable);
    }

    /**
     * Retrieves paginated invoice history for a user strictly scoped to an optional billing period window.
     */
    Page<InvoiceDTO> getInvoiceHistory(String userId, Instant startDate, Instant endDate, Pageable pageable);

    /**
     * Retrieves paginated payment history for a user.
     *
     * @param userId user identifier
     * @param pageable pagination parameters
     * @return page of payment DTOs
     */
    default Page<PaymentDTO> getPaymentHistory(String userId, Pageable pageable) {
        return getPaymentHistory(userId, null, null, pageable);
    }

    /**
     * Retrieves paginated payment history for a user strictly scoped to an optional transaction date window.
     */
    Page<PaymentDTO> getPaymentHistory(String userId, Instant startDate, Instant endDate, Pageable pageable);

    /**
     * Creates and persists a new invoice for a user and billing period.
     *
     * @param userId user identifier
     * @param invoiceId unique invoice ID
     * @param startDate start of billing period
     * @param endDate end of billing period
     * @return created invoice DTO
     */
    InvoiceDTO createInvoice(String userId, String invoiceId, Instant startDate, Instant endDate);

    /**
     * Marks an existing invoice as paid.
     *
     * @param userId user identifier
     * @param invoiceId invoice identifier
     * @return updated invoice DTO
     */
    InvoiceDTO markInvoiceAsPaid(String userId, String invoiceId);

    /**
     * Processes receipt PDF generation and confirmation email dispatch for a paid invoice.
     *
     * @param userId user identifier
     * @param invoiceId invoice identifier
     */
    void processPaidInvoiceReceiptAndNotification(String userId, String invoiceId);
}
