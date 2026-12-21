package com.example.Billing.api.controller;

import com.example.Billing.api.dto.response.CostEstimateDTO;
import com.example.Billing.api.dto.response.HealthResponse;
import com.example.Billing.api.dto.response.InvoiceDTO;
import com.example.Billing.api.dto.response.PaymentDTO;
import com.example.Billing.api.dto.response.StripeConfigResponse;
import com.example.Billing.api.resolver.CurrentUserId;
import com.example.Billing.application.service.interfaces.IBillingService;
import com.example.Billing.application.service.interfaces.ICostEstimationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/billing")
@RequiredArgsConstructor
@Tag(name = "Billing", description = "Invoices, Payments, Cost Estimates, and Billing Configuration")
public class BillingController {

    private final IBillingService billingService;
    private final ICostEstimationService costEstimationService;

    @GetMapping("/invoices")
    @Operation(summary = "List invoices", description = "Get all invoices for the current user")
    public ResponseEntity<Page<InvoiceDTO>> getInvoices(
            @CurrentUserId String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @PageableDefault(size = 15, sort = "issuedDate", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(billingService.getInvoiceHistory(userId, startDate, endDate, pageable));
    }

    @GetMapping("/invoices/{invoiceId}")
    @Operation(summary = "Get invoice details", description = "Get details of a specific invoice")
    public ResponseEntity<InvoiceDTO> getInvoice(
            @PathVariable String invoiceId,
            @CurrentUserId String userId) {
        return ResponseEntity.ok(billingService.getInvoice(userId, invoiceId));
    }

    @GetMapping("/invoices/{invoiceId}/pdf")
    @Operation(summary = "Download invoice PDF", description = "Download PDF for a specific invoice")
    public ResponseEntity<byte[]> downloadInvoicePDF(
            @PathVariable String invoiceId,
            @CurrentUserId String userId) {
        return billingService.getInvoicePDFResponse(userId, invoiceId);
    }

    @GetMapping("/cost-estimate")
    @Operation(summary = "Get cost estimate", description = "Get estimated cost for current month")
    public ResponseEntity<CostEstimateDTO> getCostEstimate(@CurrentUserId String userId) {
        return ResponseEntity.ok(costEstimationService.estimateCurrentMonthCost(userId));
    }

    @GetMapping("/health")
    @Operation(summary = "Health check", description = "Check if Billing service is healthy")
    public ResponseEntity<HealthResponse> health() {
        return ResponseEntity.ok(billingService.getHealth());
    }

    @GetMapping("/config")
    @Operation(summary = "Get billing config", description = "Get Stripe publishable key and other config")
    public ResponseEntity<StripeConfigResponse> getStripeConfig() {
        return ResponseEntity.ok(billingService.getStripeConfig());
    }

    @GetMapping("/payments")
    @Operation(summary = "Get payment history", description = "Get all payments for the current user")
    public ResponseEntity<Page<PaymentDTO>> getPaymentHistory(
            @CurrentUserId String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @PageableDefault(size = 10, sort = "transactionDate", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(billingService.getPaymentHistory(userId, startDate, endDate, pageable));
    }
}
