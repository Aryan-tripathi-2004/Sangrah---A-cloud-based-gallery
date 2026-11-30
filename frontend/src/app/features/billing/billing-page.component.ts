import { Component, ChangeDetectionStrategy, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { LayoutComponent } from '../../shared/layout/layout.component';
import { AuthService } from '../../core/auth/auth.service';
import { BillingApiService, StripeConfigResponse } from '../../core/api/services/billing-api.service';
import { formatRatePerGbDay, formatRatePerGbMonth, resolveCurrencySymbol } from './utils/billing-format.utils';
import {
  DateRangePickerComponent,
  DateRangeSelection,
  createDefaultDateRange,
} from '../../shared/components/date-range-picker/date-range-picker.component';
import { BillingOverviewComponent } from './components/billing-overview/billing-overview.component';
import { StorageExplorerComponent } from './components/storage-explorer/storage-explorer.component';
import { UsageAnalyticsComponent } from './components/usage-analytics/usage-analytics.component';
import { EventsContributorsComponent } from './components/events-contributors/events-contributors.component';
import { ActivityLogsComponent } from './components/activity-logs/activity-logs.component';
import { InvoicesBillingComponent } from './components/invoices-billing/invoices-billing.component';
import { BillingSettingsWorkspaceComponent } from './components/billing-settings-workspace/billing-settings-workspace.component';

export type WorkspaceView =
  | 'overview'
  | 'explorer'
  | 'analytics'
  | 'events'
  | 'activity'
  | 'invoices'
  | 'settings';

@Component({
  selector: 'app-billing-page',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    LayoutComponent,
    DateRangePickerComponent,
    BillingOverviewComponent,
    StorageExplorerComponent,
    UsageAnalyticsComponent,
    EventsContributorsComponent,
    ActivityLogsComponent,
    InvoicesBillingComponent,
    BillingSettingsWorkspaceComponent
  ],
  templateUrl: './billing-page.component.html'
})
export class BillingPageComponent implements OnInit {
  private readonly authService = inject(AuthService);
  private readonly billingApi = inject(BillingApiService);
  private readonly destroyRef = inject(DestroyRef);

  readonly activeView = signal<WorkspaceView>('overview');
  readonly selectedDateRange = signal<DateRangeSelection>(createDefaultDateRange('THIS_MONTH'));
  readonly accountCreatedAt = computed(() => this.authService.currentUser()?.createdAt ?? null);
  readonly showDateRangePicker = computed(() => this.activeView() !== 'settings');
  readonly stripeConfig = signal<StripeConfigResponse | null>(null);
  readonly formattedSidebarRate = computed(() => {
    const cfg = this.stripeConfig();
    const daily = cfg?.storageRatePerGbDay ?? 0.033;
    const sym = resolveCurrencySymbol(cfg?.currencySymbol || cfg?.currency);
    return `${formatRatePerGbDay(daily, sym)} (${formatRatePerGbMonth(daily, sym)})`;
  });

  ngOnInit(): void {
    this.authService.ensureCurrentUserLoaded();
    this.billingApi.getStripeConfig()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (cfg: StripeConfigResponse) => this.stripeConfig.set(cfg),
        error: () => {},
      });
  }

  readonly sidebarItems = [
    {
      id: 'overview' as WorkspaceView,
      label: 'Overview',
      icon: 'M9 19v-6a2 2 0 00-2-2H5a2 2 0 00-2 2v6a2 2 0 002 2h2a2 2 0 002-2zm0 0V9a2 2 0 012-2h2a2 2 0 012 2v10m-6 0a2 2 0 002 2h2a2 2 0 002-2m0 0V5a2 2 0 012-2h2a2 2 0 012 2v14a2 2 0 01-2 2h-2a2 2 0 01-2-2z'
    },
    {
      id: 'explorer' as WorkspaceView,
      label: 'Storage Explorer',
      icon: 'M19 11H5m14 0a2 2 0 012 2v6a2 2 0 01-2 2H5a2 2 0 01-2-2v-6a2 2 0 012-2m14 0V9a2 2 0 00-2-2M5 11V9a2 2 0 012-2m0 0V5a2 2 0 012-2h6a2 2 0 012 2v2M7 7h10'
    },
    {
      id: 'analytics' as WorkspaceView,
      label: 'Usage Analytics',
      icon: 'M16 8v8m-4-5v5m-4-2v2m-2 4h12a2 2 0 002-2V6a2 2 0 00-2-2H6a2 2 0 00-2 2v12a2 2 0 002 2z'
    },
    {
      id: 'events' as WorkspaceView,
      label: 'Events & Contributors',
      icon: 'M17 20h5v-2a3 3 0 00-5.356-1.857M17 20H7m10 0v-2c0-.656-.126-1.283-.356-1.857M7 20H2v-2a3 3 0 015.356-1.857M7 20v-2c0-.656.126-1.283.356-1.857m0 0a5.002 5.002 0 019.288 0M15 7a3 3 0 11-6 0 3 3 0 016 0zm6 3a2 2 0 11-4 0 2 2 0 014 0zM7 10a2 2 0 11-4 0 2 2 0 014 0z'
    },
    {
      id: 'activity' as WorkspaceView,
      label: 'Activity Logs',
      icon: 'M12 8v4l3 3m6-3a9 9 0 11-18 0 9 9 0 0118 0z'
    },
    {
      id: 'invoices' as WorkspaceView,
      label: 'Invoices & Billing',
      icon: 'M9 12h6m-6 4h6m2 5H7a2 2 0 01-2-2V5a2 2 0 012-2h5.586a1 1 0 01.707.293l5.414 5.414a1 1 0 01.293.707V19a2 2 0 01-2 2z'
    },
    {
      id: 'settings' as WorkspaceView,
      label: 'Billing Settings',
      icon: 'M10.325 4.317c.426-1.756 2.924-1.756 3.35 0a1.724 1.724 0 002.573 1.066c1.543-.94 3.31.826 2.37 2.37a1.724 1.724 0 001.065 2.572c1.756.426 1.756 2.924 0 3.35a1.724 1.724 0 00-1.066 2.573c.94 1.543-.826 3.31-2.37 2.37a1.724 1.724 0 00-2.572 1.065c-.426 1.756-2.924 1.756-3.35 0a1.724 1.724 0 00-2.573-1.066c-1.543.94-3.31-.826-2.37-2.37a1.724 1.724 0 00-1.065-2.572c-1.756-.426-1.756-2.924 0-3.35a1.724 1.724 0 001.066-2.573c-.94-1.543.826-3.31 2.37-2.37.996.608 2.296.07 2.572-1.065z M15 12a3 3 0 11-6 0 3 3 0 016 0z'
    }
  ];

  setView(view: WorkspaceView): void {
    this.activeView.set(view);
  }

  onRangeChange(range: DateRangeSelection): void {
    this.selectedDateRange.set(range);
  }

  getViewTitle(): string {
    const v = this.activeView();
    const item = this.sidebarItems.find(i => i.id === v);
    return item ? item.label : 'Billing';
  }

  getViewSubtitle(): string {
    switch (this.activeView()) {
      case 'overview':
        return 'Real-time pay-as-you-go storage overview, accrued costs, and breakdown';
      case 'explorer':
        return 'Browse your storage, view files by category, event, and recycle bin';
      case 'analytics':
        return 'Detailed insights into storage usage, growth trends, and costs';
      case 'events':
        return 'Event-wise storage, costs, media, and collaborator attribution';
      case 'activity':
        return 'Unified audit trail of uploads, deletions, covers, and permission changes';
      case 'invoices':
        return 'View past invoices, current charges, download PDFs, and pay via Stripe';
      case 'settings':
        return 'Manage your plan, payment methods, cost alerts, and guardrails';
      default:
        return 'Storage & Billing Workspace';
    }
  }
}
