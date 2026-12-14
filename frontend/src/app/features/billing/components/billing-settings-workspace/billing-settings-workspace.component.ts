import { Component, OnInit, inject, signal, computed, DestroyRef, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { forkJoin, of, timer } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { BillingApiService, StorageUsageSummaryResponse, UserBillingSettingsDTO } from '../../../../core/api/services/billing-api.service';
import { ConfirmDialogComponent } from '../../../../shared/components/confirm-dialog/confirm-dialog.component';
import { UiToastService } from '../../../../shared/ui/toast.service';
import { resolveBillingErrorMessage } from '../../utils/billing-format.utils';
import { SettingsPlanUsageComponent } from './settings-plan-usage/settings-plan-usage.component';
import { SettingsPaymentMethodsComponent, NewPaymentMethodPayload } from './settings-payment-methods/settings-payment-methods.component';
import { SettingsBillingAlertsComponent } from './settings-billing-alerts/settings-billing-alerts.component';
import { SettingsInvoicePreferencesComponent } from './settings-invoice-preferences/settings-invoice-preferences.component';
import { SettingsCostControlsComponent } from './settings-cost-controls/settings-cost-controls.component';

export interface BillingSettingsFormModel {
  storageAlertThreshold: number;
  estimatedBillThreshold: number;
  storageUsageAlert: boolean;
  estimatedBillAlert: boolean;
  invoiceAlert: boolean;
  emailAlerts: boolean;
  inAppAlerts: boolean;
  emailDelivery: boolean;
  inAppDelivery: boolean;
  generationSchedule: string;
  customDay: number;
  includeStorageSummary: boolean;
  includeDailyUsage: boolean;
  includeEventBreakdown: boolean;
  includeCostAndTaxes: boolean;
  includeContributorBreakdown: boolean;
  includeFileCountSummary: boolean;
  preferredFormat: string;
  monthlySpendLimitEnabled: boolean;
  monthlySpendLimit: number;
  storageLimitEnabled: boolean;
  storageLimitBytes: number;
  actionOnLimit: string;
  autoDeletionEnabled: boolean;
  excludeEventCovers: boolean;
  excludeProfilePictures: boolean;
  excludePinnedItems: boolean;
  autoDeleteOlderThanDays: number;
}

@Component({
  selector: 'app-billing-settings-workspace',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    ConfirmDialogComponent,
    SettingsPlanUsageComponent,
    SettingsPaymentMethodsComponent,
    SettingsBillingAlertsComponent,
    SettingsInvoicePreferencesComponent,
    SettingsCostControlsComponent,
  ],
  templateUrl: './billing-settings-workspace.component.html',
})
export class BillingSettingsWorkspaceComponent implements OnInit {
  private readonly api = inject(BillingApiService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly isLoading = signal<boolean>(true);
  readonly isSaving = signal<boolean>(false);
  readonly saveSuccess = signal<boolean>(false);
  readonly settings = signal<UserBillingSettingsDTO | null>(null);
  readonly pendingDeletePaymentId = signal<string | null>(null);
  readonly currency = computed(() =>
    this.settings()?.currencySymbol || this.settings()?.currency || 'INR'
  );
  readonly storageUsage = signal<StorageUsageSummaryResponse | null>(null);
  readonly activeTab = signal<'PLAN' | 'PAYMENT' | 'ALERTS' | 'INVOICES' | 'COST_CONTROLS'>('PLAN');

  readonly tabs = [
    { id: 'PLAN', label: 'Plan & Usage' },
    { id: 'PAYMENT', label: 'Payment Method' },
    { id: 'ALERTS', label: 'Billing Alerts' },
    { id: 'INVOICES', label: 'Invoice Preferences' },
    { id: 'COST_CONTROLS', label: 'Cost Controls' },
  ] as const;

  form: BillingSettingsFormModel = {
    storageAlertThreshold: 80,
    estimatedBillThreshold: 25,
    storageUsageAlert: true,
    estimatedBillAlert: true,
    invoiceAlert: true,
    emailAlerts: true,
    inAppAlerts: false,
    emailDelivery: true,
    inAppDelivery: true,
    generationSchedule: 'MONTHLY',
    customDay: 1,
    includeStorageSummary: true,
    includeDailyUsage: true,
    includeEventBreakdown: true,
    includeCostAndTaxes: true,
    includeContributorBreakdown: false,
    includeFileCountSummary: false,
    preferredFormat: 'PDF',
    monthlySpendLimitEnabled: false,
    monthlySpendLimit: 50,
    storageLimitEnabled: false,
    storageLimitBytes: 107374182400,
    actionOnLimit: 'SEND_ALERT',
    autoDeletionEnabled: false,
    excludeEventCovers: true,
    excludeProfilePictures: true,
    excludePinnedItems: false,
    autoDeleteOlderThanDays: 90,
  };

  ngOnInit(): void {
    this.loadSettings();
  }

  loadSettings(): void {
    this.isLoading.set(true);
    forkJoin({
      settings: this.api.getSettings(),
      usage: this.api.getStorageUsage().pipe(catchError(() => of(null))),
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: ({ settings, usage }) => {
        this.settings.set(settings);
        this.storageUsage.set(usage);
        this.initForm(settings);
        this.isLoading.set(false);
      },
      error: () => this.isLoading.set(false)
    });
  }

  private initForm(s: UserBillingSettingsDTO): void {
    this.form = {
      storageAlertThreshold: s.storageUsageAlertThresholdPercent ?? 80,
      estimatedBillThreshold: s.estimatedBillAlertThreshold ?? 25,
      storageUsageAlert: s.storageUsageAlertEnabled ?? true,
      estimatedBillAlert: s.estimatedBillAlertEnabled ?? true,
      invoiceAlert: s.invoiceAlertEnabled ?? true,
      emailAlerts: s.emailAlertsEnabled ?? true,
      inAppAlerts: s.inAppAlertsEnabled ?? false,
      emailDelivery: s.emailDeliveryEnabled ?? true,
      inAppDelivery: s.inAppDeliveryEnabled ?? true,
      generationSchedule: s.generationSchedule ?? 'MONTHLY',
      customDay: s.customGenerationDay ?? 1,
      includeStorageSummary: s.includeStorageSummary ?? true,
      includeDailyUsage: s.includeDailyUsage ?? true,
      includeEventBreakdown: s.includeEventBreakdown ?? true,
      includeCostAndTaxes: s.includeCostAndTaxes ?? true,
      includeContributorBreakdown: s.includeContributorBreakdown ?? false,
      includeFileCountSummary: s.includeFileCountSummary ?? false,
      preferredFormat: s.preferredFormat ?? 'PDF',
      monthlySpendLimitEnabled: s.monthlySpendLimitEnabled ?? false,
      monthlySpendLimit: s.monthlySpendLimit ?? 50,
      storageLimitEnabled: s.storageLimitEnabled ?? false,
      storageLimitBytes: s.storageLimitBytes ?? 107374182400,
      actionOnLimit: s.actionOnLimit ?? 'SEND_ALERT',
      autoDeletionEnabled: s.autoDeletionEnabled ?? false,
      excludeEventCovers: s.excludeEventCovers ?? true,
      excludeProfilePictures: s.excludeProfilePictures ?? true,
      excludePinnedItems: s.excludePinnedItems ?? false,
      autoDeleteOlderThanDays: s.autoDeleteOlderThanDays ?? 90,
    };
  }

  saveSettings(): void {
    this.isSaving.set(true);
    this.saveSuccess.set(false);
    this.api.updateSettings({
      storageUsageAlertEnabled: this.form.storageUsageAlert,
      storageUsageAlertThresholdPercent: this.form.storageAlertThreshold,
      estimatedBillAlertEnabled: this.form.estimatedBillAlert,
      estimatedBillAlertThreshold: this.form.estimatedBillThreshold,
      invoiceAlertEnabled: this.form.invoiceAlert,
      emailAlertsEnabled: this.form.emailAlerts,
      inAppAlertsEnabled: this.form.inAppAlerts,
      emailDeliveryEnabled: this.form.emailDelivery,
      inAppDeliveryEnabled: this.form.inAppDelivery,
      generationSchedule: this.form.generationSchedule,
      customGenerationDay: this.form.customDay,
      includeStorageSummary: this.form.includeStorageSummary,
      includeDailyUsage: this.form.includeDailyUsage,
      includeEventBreakdown: this.form.includeEventBreakdown,
      includeCostAndTaxes: this.form.includeCostAndTaxes,
      includeContributorBreakdown: this.form.includeContributorBreakdown,
      includeFileCountSummary: this.form.includeFileCountSummary,
      preferredFormat: this.form.preferredFormat,
      monthlySpendLimitEnabled: this.form.monthlySpendLimitEnabled,
      monthlySpendLimit: this.form.monthlySpendLimit,
      storageLimitEnabled: this.form.storageLimitEnabled,
      storageLimitBytes: this.form.storageLimitBytes,
      actionOnLimit: this.form.actionOnLimit,
      autoDeletionEnabled: this.form.autoDeletionEnabled,
      excludeEventCovers: this.form.excludeEventCovers,
      excludeProfilePictures: this.form.excludeProfilePictures,
      excludePinnedItems: this.form.excludePinnedItems,
      autoDeleteOlderThanDays: this.form.autoDeleteOlderThanDays,
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (res) => {
        this.settings.set(res);
        this.isSaving.set(false);
        this.saveSuccess.set(true);
        this.toast.success('Billing settings saved.');
        timer(3000)
          .pipe(takeUntilDestroyed(this.destroyRef))
          .subscribe(() => this.saveSuccess.set(false));
      },
      error: (err) => {
        this.isSaving.set(false);
        this.toast.error(resolveBillingErrorMessage(err, 'Failed to save billing settings.'));
      }
    });
  }

  addPayment(payload: NewPaymentMethodPayload): void {
    this.api.addPaymentMethod({
      type: payload.type,
      brand: payload.brand,
      last4Digits: payload.last4Digits,
      upiId: payload.upiId,
      isDefault: false,
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (res) => {
        this.settings.set(res);
        this.toast.success('Payment method added.');
      },
      error: (err) => {
        this.toast.error(resolveBillingErrorMessage(err, 'Failed to add payment method.'));
      },
    });
  }

  deletePayment(id: string): void {
    this.pendingDeletePaymentId.set(id);
  }

  confirmDeletePayment(): void {
    const id = this.pendingDeletePaymentId();
    this.pendingDeletePaymentId.set(null);
    if (!id) return;
    this.api.deletePaymentMethod(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => {
          this.settings.set(res);
          this.toast.success('Payment method removed.');
        },
        error: (err) => {
          this.toast.error(resolveBillingErrorMessage(err, 'Failed to remove payment method.'));
        },
      });
  }

  cancelDeletePayment(): void {
    this.pendingDeletePaymentId.set(null);
  }

  setDefaultPayment(id: string): void {
    this.api.setDefaultPaymentMethod(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => {
          this.settings.set(res);
          this.toast.success('Default payment method updated.');
        },
        error: (err) => {
          this.toast.error(resolveBillingErrorMessage(err, 'Failed to update default payment method.'));
        },
      });
  }
}
