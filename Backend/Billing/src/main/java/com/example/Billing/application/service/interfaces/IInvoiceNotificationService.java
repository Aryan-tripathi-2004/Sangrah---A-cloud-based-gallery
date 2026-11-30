package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.response.InvoiceDTO;
import com.example.Billing.infrastructure.persistence.document.InvoiceDocument;

/**
 * Coordinates billing customer email resolution and invoice/payment email dispatches.
 */
public interface IInvoiceNotificationService {

    String resolveUserEmail(String userId, String cachedEmail);

    void sendInvoiceGeneratedEmail(String userId, InvoiceDTO invoice);

    void sendPaidInvoiceReceiptEmail(InvoiceDocument invoice, byte[] pdfBytes);

    void sendPaymentFailedNotification(InvoiceDocument invoice, String failureReason);
}
