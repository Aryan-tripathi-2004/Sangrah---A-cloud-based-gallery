package com.example.Billing.api.controller;

import com.example.Billing.api.dto.request.AddPaymentMethodRequest;
import com.example.Billing.api.dto.request.UpdateBillingSettingsRequest;
import com.example.Billing.api.dto.response.UserBillingSettingsDTO;
import com.example.Billing.api.resolver.CurrentUserId;
import com.example.Billing.application.service.interfaces.IBillingSettingsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/billing/settings")
@RequiredArgsConstructor
@Tag(name = "Billing Settings", description = "Plan Preferences, Payment Methods, Alerts, and Cost Controls")
public class BillingSettingsController {

    private final IBillingSettingsService settingsService;

    @GetMapping
    @Operation(summary = "Get user billing settings across 5 tabs")
    public ResponseEntity<UserBillingSettingsDTO> getSettings(@CurrentUserId String userId) {
        return ResponseEntity.ok(settingsService.getSettings(userId));
    }

    @PutMapping
    @Operation(summary = "Update user billing settings")
    public ResponseEntity<UserBillingSettingsDTO> updateSettings(
            @CurrentUserId String userId,
            @Valid @RequestBody UpdateBillingSettingsRequest request) {
        return ResponseEntity.ok(settingsService.updateSettings(userId, request));
    }

    @PostMapping("/payment-methods")
    @Operation(summary = "Add a new saved payment method (Card or UPI)")
    public ResponseEntity<UserBillingSettingsDTO> addPaymentMethod(
            @CurrentUserId String userId,
            @Valid @RequestBody AddPaymentMethodRequest request) {
        return ResponseEntity.ok(settingsService.addPaymentMethod(userId, request));
    }

    @DeleteMapping("/payment-methods/{paymentMethodId}")
    @Operation(summary = "Remove a saved payment method")
    public ResponseEntity<UserBillingSettingsDTO> deletePaymentMethod(
            @CurrentUserId String userId,
            @PathVariable String paymentMethodId) {
        return ResponseEntity.ok(settingsService.deletePaymentMethod(userId, paymentMethodId));
    }

    @PutMapping("/payment-methods/{paymentMethodId}/default")
    @Operation(summary = "Set a saved payment method as default")
    public ResponseEntity<UserBillingSettingsDTO> setDefaultPaymentMethod(
            @CurrentUserId String userId,
            @PathVariable String paymentMethodId) {
        return ResponseEntity.ok(settingsService.setDefaultPaymentMethod(userId, paymentMethodId));
    }
}
