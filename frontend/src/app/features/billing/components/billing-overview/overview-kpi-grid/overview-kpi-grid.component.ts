import { Component, input, computed, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { BillingDashboardResponse } from '../../../../../core/api/services/billing-api.service';
import { formatBytes, formatCurrency, formatDailyCost, resolveCurrencySymbol, describeSignedPercent } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-overview-kpi-grid',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './overview-kpi-grid.component.html',
})
export class OverviewKpiGridComponent {
  readonly summary = input.required<BillingDashboardResponse['summary']>();
  readonly currency = input<string>('INR');

  readonly currencySymbol = computed(() => resolveCurrencySymbol(this.currency()));
  readonly cycleChange = computed(() => describeSignedPercent(this.summary().accruedChangePctVsLastCycle));
  readonly formatBytes = formatBytes;

  formatCurrency(val: number | null | undefined): string {
    return formatCurrency(val, this.currencySymbol());
  }

  formatDailyCost(val: number | null | undefined): string {
    return formatDailyCost(val, this.currencySymbol());
  }
}
