package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.request.AddPaymentMethodRequest;
import com.example.Billing.api.dto.request.UpdateBillingSettingsRequest;
import com.example.Billing.api.dto.response.UserBillingSettingsDTO;

public interface IBillingSettingsService {
    UserBillingSettingsDTO getSettings(String userId);
    UserBillingSettingsDTO updateSettings(String userId, UpdateBillingSettingsRequest request);
    UserBillingSettingsDTO addPaymentMethod(String userId, AddPaymentMethodRequest request);
    UserBillingSettingsDTO deletePaymentMethod(String userId, String paymentMethodId);
    UserBillingSettingsDTO setDefaultPaymentMethod(String userId, String paymentMethodId);
}
