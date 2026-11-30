package com.example.Billing.infrastructure.persistence.document;

import java.math.BigDecimal;

import com.example.Billing.shared.enums.PaymentStatus;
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
@Document(collection = "payments")
@CompoundIndexes({
    @CompoundIndex(name = "user_tx_desc_idx", def = "{ 'userId': 1, 'transactionDate': -1 }"),
    @CompoundIndex(name = "status_retry_asc_idx", def = "{ 'status': 1, 'nextRetryDate': 1 }")
})
public class PaymentDocument {

    @Id
    private String id;

    @Version
    private Long version;

    @Indexed
    private String userId;

    @Indexed
    private String invoiceId;

    private PaymentMethod paymentMethod;

    private BigDecimal amount;
    @Indexed(unique = true, sparse = true)
    private String stripePaymentIntentId;
    private String stripeChargeId;

    @Indexed
    private PaymentStatus status;  // SUCCESS, FAILED, PENDING

    private String failureReason;
    private Integer retryCount;
    private Instant nextRetryDate;

    private Instant transactionDate;
    private Instant createdAt;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class PaymentMethod {
        private String type;          // CREDIT_CARD
        private String last4Digits;
        private String brand;         // VISA, MASTERCARD, AMEX
        private Integer expiryMonth;
        private Integer expiryYear;
    }
}
