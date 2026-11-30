import { Component, input, output, computed, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { BillingDashboardResponse } from '../../../../../core/api/services/billing-api.service';
import { UserAvatarComponent } from '../../../../../shared/components/user-avatar/user-avatar.component';
import {
  describeSignedPercent,
  formatBytes,
  formatCurrency,
  formatRatePerGbDay,
  formatRatePerGbMonth,
  formatSignedBytes,
  resolveCurrencySymbol,
} from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-overview-summary-rail',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block min-w-0' },
  imports: [CommonModule, UserAvatarComponent],
  templateUrl: './overview-summary-rail.component.html',
})
export class OverviewSummaryRailComponent {
  readonly dashboard = input.required<BillingDashboardResponse>();

  readonly openBillingInfo = output<void>();
  readonly viewAllLogs = output<void>();

  readonly currencySymbol = computed(() => {
    const rail = this.dashboard().billingRail;
    return resolveCurrencySymbol(rail?.currencySymbol || rail?.currency);
  });
  readonly formattedDailyRate = computed(() => {
    const rate = this.dashboard().billingRail?.storageRate ?? 0.033;
    return formatRatePerGbDay(rate, this.currencySymbol());
  });
  readonly formattedMonthlyRate = computed(() => {
    const rate = this.dashboard().billingRail?.storageRate ?? 0.033;
    return formatRatePerGbMonth(rate, this.currencySymbol());
  });
  readonly previousCycleChange = computed(() =>
    describeSignedPercent(this.dashboard().previousCycle?.changePct)
  );

  readonly formatBytes = formatBytes;
  readonly formatSignedBytes = formatSignedBytes;

  formatCurrency(val: number | null | undefined): string {
    return formatCurrency(val, this.currencySymbol());
  }
}
