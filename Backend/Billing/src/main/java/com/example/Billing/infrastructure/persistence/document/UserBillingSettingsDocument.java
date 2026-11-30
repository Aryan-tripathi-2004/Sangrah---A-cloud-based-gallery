package com.example.Billing.infrastructure.persistence.document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "user_billing_settings")
public class UserBillingSettingsDocument {

    @Id
    private String id;

    @Version
    private Long version;

    @Indexed(unique = true)
    private String userId;

    // --- Tab 1: Plan & Usage ---
    @Builder.Default
    private String planName = "Pay-As-You-Go";
    @Builder.Default
    private String planStatus = "Active";
    @Builder.Default
    private Long freeTierBytes = 0L;
    @Builder.Default
    private BigDecimal storageRatePerGbDay = new BigDecimal("0.0333333333");
    @Builder.Default
    private Integer minBillingDays = 1;

    // --- Tab 2: Payment Methods ---
    private String stripeCustomerId;
    @Builder.Default
    private List<SavedPaymentMethod> paymentMethods = new ArrayList<>();

    // --- Tab 3: Billing Alerts ---
    @Builder.Default
    private Boolean storageUsageAlertEnabled = true;
    @Builder.Default
    private Integer storageUsageAlertThresholdPercent = 80;
    @Builder.Default
    private Boolean estimatedBillAlertEnabled = true;
    @Builder.Default
    private BigDecimal estimatedBillAlertThreshold = new BigDecimal("25.00");
    @Builder.Default
    private Boolean invoiceAlertEnabled = true;
    @Builder.Default
    private Boolean emailAlertsEnabled = true;
    @Builder.Default
    private Boolean inAppAlertsEnabled = false;
    private String alertEmail;

    // --- Tab 4: Invoice Preferences ---
    @Builder.Default
    private Boolean emailDeliveryEnabled = true;
    @Builder.Default
    private Boolean inAppDeliveryEnabled = true;
    private String deliveryEmail;
    @Builder.Default
    private String generationSchedule = "MONTHLY"; // MONTHLY, CUSTOM_DAY
    @Builder.Default
    private Integer customGenerationDay = 1;
    @Builder.Default
    private Boolean includeStorageSummary = true;
    @Builder.Default
    private Boolean includeDailyUsage = true;
    @Builder.Default
    private Boolean includeEventBreakdown = true;
    @Builder.Default
    private Boolean includeCostAndTaxes = true;
    @Builder.Default
    private Boolean includeContributorBreakdown = false;
    @Builder.Default
    private Boolean includeFileCountSummary = false;
    @Builder.Default
    private String preferredFormat = "PDF"; // PDF, CSV

    // --- Tab 5: Cost Controls ---
    @Builder.Default
    private Boolean monthlySpendLimitEnabled = false;
    @Builder.Default
    private BigDecimal monthlySpendLimit = new BigDecimal("50.00");
    @Builder.Default
    private Boolean storageLimitEnabled = false;
    @Builder.Default
    private Long storageLimitBytes = 107374182400L; // 100 GB default
    @Builder.Default
    private String actionOnLimit = "SEND_ALERT"; // SEND_ALERT, BLOCK_UPLOADS
    @Builder.Default
    private Boolean autoDeletionEnabled = false; // MUST default to false
    @Builder.Default
    private Boolean excludeEventCovers = true;
    @Builder.Default
    private Boolean excludeProfilePictures = true;
    @Builder.Default
    private Boolean excludePinnedItems = false;
    @Builder.Default
    private Integer autoDeleteOlderThanDays = 90;

    // --- Backward Compatibility Fields ---
    private BillingAddress billing;
    private BillingPreferences preferences;
    @Builder.Default
    private BigDecimal totalPaidAllTime = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal outstandingBalance = BigDecimal.ZERO;

    private Instant createdAt;
    private Instant updatedAt;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class SavedPaymentMethod {
        private String id;
        private String stripePaymentMethodId;
        private String type; // CARD, UPI
        private String brand; // VISA, MASTERCARD, AMEX, UPI
        private String last4Digits;
        private String upiId;
        private Integer expiryMonth;
        private Integer expiryYear;
        private Boolean isDefault;
        private Instant addedDate;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class BillingAddress {
        private String email;
        private String address;
        private String city;
        private String postalCode;
        private String country;
        private String taxId;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class BillingPreferences {
        private Boolean autoPayEnabled;
        private Boolean invoiceEmail;
        private BigDecimal costAlertThreshold;
    }
}
