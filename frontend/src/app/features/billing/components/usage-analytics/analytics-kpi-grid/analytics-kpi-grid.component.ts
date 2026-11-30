import { Component, input, computed, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { UsageAnalyticsResponse } from '../../../../../core/api/services/billing-api.service';
import {
  describeSignedPercent,
  formatBytes,
  formatCurrency,
  formatRatePerGbDay,
  formatRatePerGbMonth,
  formatSignedBytes,
  resolveCurrencySymbol,
} from '../../../utils/billing-format.utils';
import { AnalyticsMetricTab } from '../../shared/storage-trend-chart/storage-trend-chart.component';

@Component({
  selector: 'app-analytics-kpi-grid',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './analytics-kpi-grid.component.html',
})
export class AnalyticsKpiGridComponent {
  readonly data = input.required<UsageAnalyticsResponse>();
  readonly activeTab = input.required<AnalyticsMetricTab>();
  readonly currency = input<string>('INR');
  readonly storageRatePerGbDay = input<number>(0.033);

  readonly currencySymbol = computed(() => resolveCurrencySymbol(this.currency()));
  readonly formattedDailyRate = computed(() => formatRatePerGbDay(this.storageRatePerGbDay(), this.currencySymbol()));
  readonly formattedMonthlyRate = computed(() => formatRatePerGbMonth(this.storageRatePerGbDay(), this.currencySymbol()));

  readonly totalPeriodCost = computed(() =>
    (this.data().trend || []).reduce((sum, pt) => sum + (pt.estimatedCost || 0), 0)
  );
  readonly peakCost = computed(() => {
    const pts = this.data().trend || [];
    return pts.length > 0 ? Math.max(...pts.map((pt) => pt.estimatedCost || 0)) : 0;
  });
  readonly latestActiveFiles = computed(() => {
    const pts = this.data().trend || [];
    return pts.length > 0 ? (pts[pts.length - 1].activeFileCount || 0) : 0;
  });
  readonly peakFiles = computed(() => {
    const pts = this.data().trend || [];
    return pts.length > 0 ? Math.max(...pts.map((pt) => pt.activeFileCount || 0)) : 0;
  });
  readonly netDeltaBytes = computed(() =>
    (this.data().totalUploadsBytes || 0) - (this.data().totalDeletionsBytes || 0)
  );
  readonly isNetGrowth = computed(() => this.netDeltaBytes() >= 0);
  readonly formattedNetDelta = computed(() => formatSignedBytes(this.netDeltaBytes()));
  readonly uploadsChange = computed(() => describeSignedPercent(this.data().totalUploadsChangePct));
  readonly deletionsChange = computed(() => describeSignedPercent(this.data().totalDeletionsChangePct));
  readonly formattedUploadedBytes = computed(() =>
    formatSignedBytes(Math.max(0, this.data().totalUploadsBytes || 0))
  );
  readonly formattedDeletedBytes = computed(() => {
    const deleted = this.data().totalDeletionsBytes || 0;
    return deleted > 0 ? `-${formatBytes(deleted)}` : '0 B';
  });
  readonly totalContributors = computed(() => this.data().contributors?.length || 0);
  readonly ownerSharePercent = computed(() => this.data().contributors?.[0]?.sharePercentage ?? 100);
  readonly collaboratorCount = computed(() => Math.max(0, this.totalContributors() - 1));

  readonly formatBytes = formatBytes;

  formatCurrency(val: number | null | undefined): string {
    return formatCurrency(val, this.currencySymbol());
  }
}
