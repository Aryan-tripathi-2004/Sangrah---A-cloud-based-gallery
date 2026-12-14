package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.CheckoutSessionResponse;
import com.example.Billing.api.dto.response.PaymentStatusResponse;
import com.example.Billing.application.service.interfaces.IBillingSettingsInitializer;
import com.example.Billing.application.service.interfaces.IInvoiceNotificationService;
import com.example.Billing.application.service.interfaces.IStripeGateway;
import com.example.Billing.application.service.interfaces.IStripePaymentService;
import com.example.Billing.infrastructure.event.InvoicePaidEvent;
import com.example.Billing.infrastructure.event.PaymentFailedEvent;
import com.example.Billing.infrastructure.persistence.document.InvoiceDocument;
import com.example.Billing.infrastructure.persistence.document.PaymentDocument;
import com.example.Billing.infrastructure.persistence.document.UserBillingSettingsDocument;
import com.example.Billing.infrastructure.persistence.repository.InvoiceRepository;
import com.example.Billing.infrastructure.persistence.repository.PaymentRepository;
import com.example.Billing.infrastructure.persistence.repository.UserBillingSettingsRepository;
import com.example.Billing.shared.enums.InvoiceStatus;
import com.example.Billing.shared.enums.PaymentStatus;
import com.example.Billing.shared.exception.BillingProcessingException;
import com.example.Billing.shared.exception.ForbiddenOperationException;
import com.example.Billing.shared.exception.ResourceNotFoundException;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Orchestrates payment intent lifecycles, webhook/sync reconciliation, and failed-payment retries.
 * Delegates Stripe SDK calls to {@link IStripeGateway}, defaults to {@link IBillingSettingsInitializer},
 * and notification dispatch to {@link IInvoiceNotificationService}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StripePaymentServiceImpl implements IStripePaymentService {

    private final PaymentRepository paymentRepository;
    private final InvoiceRepository invoiceRepository;
    private final UserBillingSettingsRepository settingsRepository;
    private final IBillingSettingsInitializer settingsInitializer;
    private final IInvoiceNotificationService invoiceNotificationService;
    private final IStripeGateway stripeGateway;
    private final ApplicationEventPublisher eventPublisher;

    @Value("${billing.payment.retry.max-attempts:3}")
    private int maxPaymentRetries;

    @Value("${billing.payment.retry.interval-hours:24}")
    private long paymentRetryIntervalHours;

    @Override
    public String createPaymentIntent(String userId, String invoiceId, BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalStateException("Invoice payment amount must be positive");
        }

        Optional<InvoiceDocument> existingInvoice = invoiceRepository.findByInvoiceId(invoiceId);
        if (existingInvoice.isPresent()) {
            InvoiceDocument inv = existingInvoice.get();
            if (!userId.equals(inv.getUserId())) {
                throw new ForbiddenOperationException("Unauthorized access to invoice");
            }
            if (inv.getStatus() == InvoiceStatus.PAID) {
                throw new IllegalStateException("Invoice is already paid: " + invoiceId);
            }
        }

        try {
            UserBillingSettingsDocument settings = settingsInitializer.getOrInitialize(userId);
            if (settings.getStripeCustomerId() == null || settings.getStripeCustomerId().isBlank()) {
                String cachedEmail = settings.getBilling() != null ? settings.getBilling().getEmail() : null;
                String resolvedEmail = invoiceNotificationService.resolveUserEmail(userId, cachedEmail);
                String customerId = stripeGateway.createCustomer(userId, resolvedEmail);
                settings.setStripeCustomerId(customerId);
                settings.setUpdatedAt(Instant.now());
                settingsRepository.save(settings);
            }

            PaymentIntent intent = stripeGateway.createPaymentIntent(
                    amount,
                    settings.getStripeCustomerId(),
                    invoiceId,
                    Map.of("invoiceId", invoiceId, "userId", userId));

            existingInvoice.ifPresent(inv -> {
                inv.setPaymentIntentId(intent.getId());
                inv.setUpdatedAt(Instant.now());
                invoiceRepository.save(inv);
            });

            return intent.getClientSecret();
        } catch (StripeException e) {
            log.error("Failed to create Stripe payment intent for invoice {}: {}", invoiceId, e.getMessage(), e);
            throw new BillingProcessingException("Stripe payment intent creation failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void handlePaymentSuccess(String paymentIntentId) {
        log.info("Processing successful payment: {}", paymentIntentId);
        try {
            PaymentIntent intent = stripeGateway.retrievePaymentIntent(paymentIntentId);
            List<InvoiceDocument> invoices = invoiceRepository.findByPaymentIntentId(paymentIntentId);
            if (invoices.isEmpty()) {
                log.warn("No invoice found for payment intent: {}", paymentIntentId);
                return;
            }
            InvoiceDocument invoice = invoices.get(0);
            recordSuccessfulPayment(invoice, intent, paymentIntentId);
        } catch (StripeException e) {
            log.error("Error processing payment success for {}", paymentIntentId, e);
            throw new BillingProcessingException("Stripe communication failed during payment success sync.", e);
        }
    }

    @Override
    public void handlePaymentFailed(String paymentIntentId, String failureReason) {
        log.info("Processing failed payment: {} - {}", paymentIntentId, failureReason);
        try {
            PaymentIntent intent = stripeGateway.retrievePaymentIntent(paymentIntentId);
            List<InvoiceDocument> invoices = invoiceRepository.findByPaymentIntentId(paymentIntentId);
            if (invoices.isEmpty()) {
                log.warn("No invoice found for failed payment intent: {}", paymentIntentId);
                return;
            }

            InvoiceDocument invoice = invoices.get(0);
            BigDecimal amount = resolveInvoiceOrIntentAmount(invoice, intent);

            if (paymentRepository.findByStripePaymentIntentId(paymentIntentId).isEmpty()) {
                PaymentDocument payment = PaymentDocument.builder()
                        .userId(invoice.getUserId())
                        .invoiceId(invoice.getInvoiceId())
                        .amount(amount)
                        .status(PaymentStatus.FAILED)
                        .stripePaymentIntentId(paymentIntentId)
                        .stripeChargeId(intent.getLatestCharge())
                        .failureReason(failureReason)
                        .retryCount(0)
                        .nextRetryDate(Instant.now().plus(Duration.ofHours(paymentRetryIntervalHours)))
                        .transactionDate(Instant.now())
                        .createdAt(Instant.now())
                        .build();
                paymentRepository.save(payment);
            }

            invoiceNotificationService.sendPaymentFailedNotification(invoice, failureReason);
            eventPublisher.publishEvent(new PaymentFailedEvent(
                    this, invoice.getInvoiceId(), invoice.getUserId(), failureReason, 0));
        } catch (StripeException e) {
            log.error("Error processing payment failure for {}", paymentIntentId, e);
            throw new BillingProcessingException("Stripe communication failed during payment failure sync.", e);
        }
    }

    @Override
    public void retryFailedPayments() {
        List<PaymentDocument> failedPayments = paymentRepository
                .findByStatusAndNextRetryDateLessThanEqualOrderByNextRetryDateAsc(PaymentStatus.FAILED, Instant.now());
        if (failedPayments == null || failedPayments.isEmpty()) {
            return;
        }

        for (PaymentDocument payment : failedPayments) {
            int retries = payment.getRetryCount() != null ? payment.getRetryCount() : 0;
            if (retries >= maxPaymentRetries) {
                continue;
            }
            try {
                Optional<InvoiceDocument> invoiceOpt = invoiceRepository.findByInvoiceId(payment.getInvoiceId())
                        .or(() -> invoiceRepository.findById(payment.getInvoiceId()));
                if (invoiceOpt.isEmpty()) {
                    continue;
                }
                InvoiceDocument invoice = invoiceOpt.get();
                if (!InvoiceStatus.PENDING.equals(invoice.getStatus())) {
                    continue;
                }
                BigDecimal amount = invoice.getCharges() != null && invoice.getCharges().getTotalAmount() != null
                        ? invoice.getCharges().getTotalAmount()
                        : BigDecimal.ZERO;
                if (amount.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }

                UserBillingSettingsDocument settings = settingsRepository.findByUserId(payment.getUserId())
                        .orElse(null);
                String customerId = settings != null ? settings.getStripeCustomerId() : null;
                String paymentMethodId = resolveDefaultPaymentMethodId(settings);

                if (customerId == null || customerId.isBlank() || paymentMethodId == null) {
                    log.warn("Skipping off-session retry for payment {} (invoice {}): no saved Stripe customer or default payment method",
                            payment.getId(), invoice.getInvoiceId());
                    payment.setRetryCount(retries + 1);
                    payment.setFailureReason("No saved payment method available for automatic retry");
                    payment.setNextRetryDate(Instant.now().plus(Duration.ofHours(paymentRetryIntervalHours)));
                    paymentRepository.save(payment);
                    continue;
                }

                PaymentIntent intent = stripeGateway.createOffSessionPaymentIntent(
                        amount,
                        customerId,
                        paymentMethodId,
                        invoice.getInvoiceId(),
                        Map.of(
                                "invoiceId", invoice.getInvoiceId(),
                                "userId", payment.getUserId(),
                                "retryAttempt", String.valueOf(retries + 1)
                        ));
                invoice.setPaymentIntentId(intent.getId());
                invoice.setUpdatedAt(Instant.now());
                invoiceRepository.save(invoice);

                payment.setRetryCount(retries + 1);
                if ("succeeded".equalsIgnoreCase(intent.getStatus())) {
                    payment.setStatus(PaymentStatus.SUCCESS);
                    payment.setStripePaymentIntentId(intent.getId());
                    payment.setStripeChargeId(intent.getLatestCharge());
                    payment.setFailureReason(null);
                    payment.setTransactionDate(Instant.now());
                    paymentRepository.save(payment);
                    recordSuccessfulPayment(invoice, intent, intent.getId());
                } else {
                    payment.setNextRetryDate(Instant.now().plus(Duration.ofHours(paymentRetryIntervalHours)));
                    paymentRepository.save(payment);
                }
            } catch (StripeException e) {
                log.warn("Off-session retry failed for payment {}: {}", payment.getId(), e.getMessage());
                payment.setRetryCount(retries + 1);
                payment.setFailureReason(e.getMessage());
                payment.setNextRetryDate(Instant.now().plus(Duration.ofHours(paymentRetryIntervalHours)));
                paymentRepository.save(payment);
                invoiceRepository.findByInvoiceId(payment.getInvoiceId())
                        .or(() -> invoiceRepository.findById(payment.getInvoiceId()))
                        .ifPresent(inv -> {
                            invoiceNotificationService.sendPaymentFailedNotification(inv, e.getMessage());
                            eventPublisher.publishEvent(new PaymentFailedEvent(
                                    this, inv.getInvoiceId(), payment.getUserId(), e.getMessage(), retries + 1));
                        });
            } catch (Exception e) {
                log.error("Error retrying payment {}: {}", payment.getId(), e.getMessage(), e);
            }
        }
    }

    @Override
    public void syncPaymentStatusWithStripe(String invoiceId, String paymentIntentId) {
        log.info("Syncing payment status from Stripe for payment intent: {}", paymentIntentId);
        try {
            PaymentIntent intent = stripeGateway.retrievePaymentIntent(paymentIntentId);
            InvoiceDocument invoice = invoiceRepository.findByInvoiceId(invoiceId).orElse(null);
            if (invoice == null) {
                log.warn("Invoice not found during Stripe sync: {}", invoiceId);
                return;
            }

            String status = intent.getStatus();
            if ("succeeded".equals(status)) {
                recordSuccessfulPayment(invoice, intent, paymentIntentId);
            } else if ("processing".equals(status)) {
                invoice.setUpdatedAt(Instant.now());
                invoiceRepository.save(invoice);
            } else {
                log.info("Stripe PaymentIntent {} status for invoice {}: {}", paymentIntentId, invoiceId, status);
            }
        } catch (StripeException e) {
            log.error("Error syncing payment status from Stripe: {}", e.getMessage(), e);
            throw new BillingProcessingException("Stripe communication failed during payment status sync.", e);
        }
    }

    @Override
    public PaymentStatusResponse syncPaymentStatus(String invoiceId, String userId) {
        InvoiceDocument invoice = invoiceRepository.findByInvoiceId(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + invoiceId));

        if (!invoice.getUserId().equals(userId)) {
            throw new ForbiddenOperationException("Unauthorized access to invoice");
        }

        if (invoice.getPaymentIntentId() != null && !invoice.getPaymentIntentId().isBlank()) {
            syncPaymentStatusWithStripe(invoiceId, invoice.getPaymentIntentId());
        }
        return getPaymentStatus(userId, invoiceId);
    }

    @Override
    public CheckoutSessionResponse createCheckoutSession(String userId, String invoiceId) {
        InvoiceDocument invoice = invoiceRepository.findByInvoiceId(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + invoiceId));

        if (!invoice.getUserId().equals(userId)) {
            throw new ForbiddenOperationException("Unauthorized access to invoice");
        }
        if (invoice.getStatus() == InvoiceStatus.PAID) {
            throw new IllegalStateException("Invoice is already paid: " + invoiceId);
        }

        BigDecimal amount = invoice.getCharges() != null && invoice.getCharges().getTotalAmount() != null
                ? invoice.getCharges().getTotalAmount()
                : BigDecimal.ZERO;
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalStateException("Cannot initiate checkout for non-positive invoice amount");
        }

        String clientSecret = createPaymentIntent(userId, invoiceId, amount);
        return CheckoutSessionResponse.builder()
                .invoiceId(invoiceId)
                .clientSecret(clientSecret)
                .amount(amount)
                .currency(stripeGateway.getCurrency())
                .build();
    }

    @Override
    public PaymentStatusResponse getPaymentStatus(String userId, String invoiceId) {
        InvoiceDocument invoice = invoiceRepository.findByInvoiceId(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice not found: " + invoiceId));

        if (!invoice.getUserId().equals(userId)) {
            throw new ForbiddenOperationException("Unauthorized access to invoice");
        }

        return PaymentStatusResponse.builder()
                .invoiceId(invoiceId)
                .status(invoice.getStatus() != null ? invoice.getStatus().name() : "UNKNOWN")
                .paidDate(invoice.getPaidDate())
                .build();
    }

    private void recordSuccessfulPayment(InvoiceDocument invoice, PaymentIntent intent, String paymentIntentId) {
        boolean wasAlreadyPaid = invoice.getStatus() == InvoiceStatus.PAID;
        if (!wasAlreadyPaid) {
            invoice.setStatus(InvoiceStatus.PAID);
            invoice.setPaidDate(Instant.now());
            invoice.setUpdatedAt(Instant.now());
            invoiceRepository.save(invoice);
        }

        BigDecimal amount = resolveIntentOrInvoiceAmount(intent, invoice);
        boolean paymentRecordedNow = false;
        if (paymentRepository.findByStripePaymentIntentId(paymentIntentId).isEmpty()) {
            PaymentDocument payment = PaymentDocument.builder()
                    .userId(invoice.getUserId())
                    .invoiceId(invoice.getInvoiceId())
                    .amount(amount)
                    .status(PaymentStatus.SUCCESS)
                    .stripePaymentIntentId(paymentIntentId)
                    .stripeChargeId(intent.getLatestCharge())
                    .transactionDate(Instant.now())
                    .createdAt(Instant.now())
                    .build();
            paymentRepository.save(payment);
            paymentRecordedNow = true;
        }

        if (!wasAlreadyPaid || paymentRecordedNow) {
            eventPublisher.publishEvent(new InvoicePaidEvent(
                    this, invoice.getInvoiceId(), invoice.getUserId(), amount));
        }
    }

    private String resolveDefaultPaymentMethodId(UserBillingSettingsDocument settings) {
        if (settings == null || settings.getPaymentMethods() == null || settings.getPaymentMethods().isEmpty()) {
            return null;
        }
        return settings.getPaymentMethods().stream()
                .filter(pm -> pm != null && pm.getStripePaymentMethodId() != null && !pm.getStripePaymentMethodId().isBlank())
                .sorted((a, b) -> Boolean.compare(Boolean.TRUE.equals(b.getIsDefault()), Boolean.TRUE.equals(a.getIsDefault())))
                .map(UserBillingSettingsDocument.SavedPaymentMethod::getStripePaymentMethodId)
                .findFirst()
                .orElse(null);
    }

    private BigDecimal resolveIntentOrInvoiceAmount(PaymentIntent intent, InvoiceDocument invoice) {
        if (intent != null && intent.getAmount() != null) {
            return BigDecimal.valueOf(intent.getAmount())
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        }
        return (invoice.getCharges() != null && invoice.getCharges().getTotalAmount() != null)
                ? invoice.getCharges().getTotalAmount()
                : BigDecimal.ZERO;
    }

    private BigDecimal resolveInvoiceOrIntentAmount(InvoiceDocument invoice, PaymentIntent intent) {
        if (invoice.getCharges() != null && invoice.getCharges().getTotalAmount() != null) {
            return invoice.getCharges().getTotalAmount();
        }
        return resolveIntentOrInvoiceAmount(intent, invoice);
    }
}
