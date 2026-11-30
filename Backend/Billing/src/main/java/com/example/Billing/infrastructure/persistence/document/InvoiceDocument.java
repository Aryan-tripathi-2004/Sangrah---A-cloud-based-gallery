package com.example.Billing.infrastructure.persistence.document;

import java.math.BigDecimal;

import com.example.Billing.shared.enums.InvoiceStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "invoices")
@CompoundIndexes({
    @CompoundIndex(name = "user_issued_desc_idx", def = "{ 'userId': 1, 'issuedDate': -1 }"),
    @CompoundIndex(name = "user_period_idx", def = "{ 'userId': 1, 'billingPeriod.startDate': 1, 'billingPeriod.endDate': 1 }"),
    @CompoundIndex(name = "status_due_asc_idx", def = "{ 'status': 1, 'dueDate': 1 }")
})
public class InvoiceDocument {

    @Id
    private String id;

    @Version
    private Long version;

    @Indexed(unique = true)
    private String invoiceId;  // e.g., "INV-2026-01-00123"

    @Indexed
    private String userId;

    private String userEmail;  // Store email for email notifications

    private BillingPeriod billingPeriod;
    private StorageMetrics storageMetrics;
    private Charges charges;

    @Indexed
    private InvoiceStatus status;  // PENDING, PAID, OVERDUE

    private Instant issuedDate;
    private Instant dueDate;
    private Instant paidDate;

    private String paymentIntentId;  // Stripe payment intent ID

    private byte[] pdfContent;       // PDF stored as binary blob
    private Instant pdfGeneratedAt;  // When PDF was generated
    private String pdfUrl;           // Future: S3/CDN URL for PDF

    private Instant createdAt;
    private Instant updatedAt;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class BillingPeriod {
        private Instant startDate;
        private Instant endDate;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class StorageMetrics {
        private BigDecimal imageGBDays;
        private BigDecimal imageCost;
        private BigDecimal videoGBDays;
        private BigDecimal videoCost;
        private BigDecimal totalGBDays;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Charges {
        private BigDecimal storageRate;  // e.g., 0.0333333333 INR per GB-day
        private BigDecimal subtotal;
        private BigDecimal taxRate;
        private BigDecimal tax;
        private BigDecimal totalAmount;
        private String currency;
    }
}
