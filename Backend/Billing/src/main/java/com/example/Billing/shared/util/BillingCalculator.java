package com.example.Billing.shared.util;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

@Slf4j
@Getter
@Component
public class BillingCalculator {

    @Value("${billing.storage-rate-per-gb-day:0.0333333333}")
    private BigDecimal storageRatePerGbDay;

    @Value("${billing.currency:INR}")
    private String currency;

    @Value("${billing.currency-symbol:₹}")
    private String configuredCurrencySymbol;

    @Value("${billing.monthly-invoice.zone:Asia/Kolkata}")
    private String billingZoneId;

    public ZoneId getBillingZone() {
        if (billingZoneId == null || billingZoneId.isBlank()) {
            return ZoneId.of("Asia/Kolkata");
        }
        try {
            return ZoneId.of(billingZoneId.trim());
        } catch (Exception ex) {
            return ZoneId.of("Asia/Kolkata");
        }
    }

    public String getCurrencySymbol() {
        if ("USD".equalsIgnoreCase(currency)) {
            return "$";
        }
        if (configuredCurrencySymbol != null && !configuredCurrencySymbol.isBlank()) {
            return configuredCurrencySymbol;
        }
        return "₹";
    }

    /**
     * ASCII-safe currency prefix for PDF fonts (such as standard Type1 Helvetica)
     * that do not contain the Unicode Rupee glyph.
     */
    public String getPdfCurrencyPrefix() {
        if ("USD".equalsIgnoreCase(currency)) {
            return "$";
        }
        String code = (currency != null && !currency.isBlank()) ? currency.trim().toUpperCase(Locale.ROOT) : "INR";
        return code + " ";
    }

    public static final double BYTES_PER_GB = 1_073_741_824.0;  // 1 GB

    /**
     * Calculate byte-days for a stored file
     * @param sizeBytes File size in bytes
     * @param uploadDate When file was uploaded
     * @param deletedDate When file was deleted (null if still stored)
     * @return GB-days
     */
    public BigDecimal calculateGBDays(Long sizeBytes, Instant uploadDate, Instant deletedDate) {
        if (sizeBytes == null || uploadDate == null) {
            return BigDecimal.ZERO;
        }

        // Determine end date
        Instant endDate = deletedDate != null ? deletedDate : Instant.now();

        // Calculate days stored
        long daysBetween = ChronoUnit.DAYS.between(uploadDate, endDate);
        if (daysBetween <= 0) {
            daysBetween = 1;  // Minimum 1 day
        }

        // Convert bytes to GB and multiply by days
        BigDecimal gbAmount = BigDecimal.valueOf(sizeBytes).divide(BigDecimal.valueOf(BYTES_PER_GB), 6, RoundingMode.HALF_UP);
        BigDecimal gbDays = gbAmount.multiply(BigDecimal.valueOf(daysBetween));

        log.debug("GB-Days calculation: {} bytes, {} days = {} GB-days",
            sizeBytes, daysBetween, gbDays);

        return gbDays;
    }

    /**
     * Calculate cost for GB-days at storage rate
     * @param gbDays GB-days to charge for
     * @return Cost in the configured billing currency
     */
    public BigDecimal calculateCost(BigDecimal gbDays) {
        if (gbDays == null || gbDays.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        }
        return gbDays.multiply(storageRatePerGbDay).setScale(4, RoundingMode.HALF_UP);
    }

    public BigDecimal calculateDailyCost(long activeStorageBytes) {
        if (activeStorageBytes <= 0) {
            return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        }
        BigDecimal gbAmount = BigDecimal.valueOf(activeStorageBytes).divide(BigDecimal.valueOf(BYTES_PER_GB), 6, RoundingMode.HALF_UP);
        return gbAmount.multiply(storageRatePerGbDay).setScale(4, RoundingMode.HALF_UP);
    }

    /**
     * Calculate cost with tax
     * @param subtotal Cost before tax
     * @param taxRate Tax rate as decimal (e.g., 0.08 for 8%)
     * @return Total with tax
     */
    public BigDecimal calculateWithTax(BigDecimal subtotal, BigDecimal taxRate) {
        if (subtotal == null || subtotal.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        if (taxRate == null || taxRate.compareTo(BigDecimal.ZERO) <= 0) {
            return subtotal;
        }
        BigDecimal tax = subtotal.multiply(taxRate).setScale(2, RoundingMode.HALF_UP);
        return subtotal.add(tax);
    }

    /**
     * Get the first and last day of previous month
     * @return [startOfPreviousMonth, endOfPreviousMonth]
     */
    public Instant[] getPreviousMonthRange() {
        ZoneId zone = getBillingZone();
        LocalDate today = LocalDate.now(zone);
        YearMonth previousMonth = YearMonth.from(today).minusMonths(1);

        Instant start = previousMonth.atDay(1)
            .atStartOfDay(zone)
            .toInstant();

        Instant end = previousMonth.atEndOfMonth()
            .atStartOfDay(zone)
            .plusDays(1) // Utilize declarative date arithmetic
            .toInstant();

        return new Instant[] { start, end };
    }

    /**
     * Get current month's start date
     */
    public Instant getCurrentMonthStart() {
        ZoneId zone = getBillingZone();
        LocalDate today = LocalDate.now(zone);
        return today.withDayOfMonth(1)
            .atStartOfDay(zone)
            .toInstant();
    }

    /**
     * Project monthly cost based on current usage
     * @param currentGBDays Current month's GB-days used so far
     * @param daysElapsed Days elapsed in current month
     * @return Projected total for full month
     */
    public BigDecimal projectMonthlyTotal(BigDecimal currentGBDays, Integer daysElapsed) {
        if (currentGBDays == null || currentGBDays.compareTo(BigDecimal.ZERO) <= 0 || daysElapsed == null || daysElapsed <= 0) {
            return BigDecimal.ZERO;
        }

        // Dynamically calculate the actual number of days in the current month
        int daysInCurrentMonth = YearMonth.now(getBillingZone()).lengthOfMonth();

        BigDecimal projectedGBDays = currentGBDays
            .divide(BigDecimal.valueOf(daysElapsed), 4, RoundingMode.HALF_UP)
            .multiply(BigDecimal.valueOf(daysInCurrentMonth));

        return calculateCost(projectedGBDays);
    }

    /**
     * Format bytes to human-readable string
     */
    public String formatBytes(Long bytes) {
        if (bytes == null || bytes <= 0) return "0 B";

        final String[] units = new String[] { "B", "KB", "MB", "GB", "TB" };
        int unitIndex = 0;
        double size = bytes.doubleValue();

        while (size >= 1024 && unitIndex < units.length - 1) {
            size /= 1024;
            unitIndex++;
        }

        return String.format("%.2f %s", size, units[unitIndex]);
    }

    /**
     * Format amount as configured billing currency
     */
    public String formatCurrency(BigDecimal amount) {
        double value = amount != null ? amount.doubleValue() : 0.0;
        return String.format("%s%.2f", getCurrencySymbol(), value);
    }

    /**
     * Format monetary amount safely for standard PDF Type1 fonts.
     */
    public String formatCurrencyForPdf(BigDecimal amount) {
        double value = amount != null ? amount.doubleValue() : 0.0;
        return String.format("%s%.2f", getPdfCurrencyPrefix(), value);
    }

    /**
     * Format unit storage rate safely for standard PDF Type1 fonts.
     */
    public String formatRateForPdf(BigDecimal rate) {
        double value = rate != null ? rate.doubleValue() : 0.0;
        return String.format("%s%.4f", getPdfCurrencyPrefix(), value);
    }

    /**
     * Generate invoice ID for previous billing month
     * Format: INV-YYYY-MM-XXXXX
     */
    public String generateInvoiceId(int sequenceNumber) {
        YearMonth previousMonth = YearMonth.now(getBillingZone()).minusMonths(1);
        return generateInvoiceId(sequenceNumber, previousMonth);
    }

    /**
     * Generate invoice ID matching a specific billing month.
     * Format: INV-YYYY-MM-XXXXX
     */
    public String generateInvoiceId(int sequenceNumber, YearMonth billingMonth) {
        YearMonth resolved = billingMonth != null ? billingMonth : YearMonth.now(getBillingZone()).minusMonths(1);
        return String.format("INV-%d-%02d-%05d",
            resolved.getYear(),
            resolved.getMonthValue(),
            sequenceNumber);
    }
}
