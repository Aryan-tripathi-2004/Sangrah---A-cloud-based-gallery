import { Component, input, output, computed, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { StorageUsageSummaryResponse, UserBillingSettingsDTO } from '../../../../../core/api/services/billing-api.service';
import { formatBytes, formatRatePerGbDay, formatRatePerGbMonth, resolveCurrencySymbol } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-settings-plan-usage',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './settings-plan-usage.component.html',
})
export class SettingsPlanUsageComponent {
  readonly settings = input<UserBillingSettingsDTO | null>(null);
  readonly usage = input<StorageUsageSummaryResponse | null>(null);

  readonly configureAlerts = output<void>();

  readonly formatBytes = formatBytes;
  readonly formatRatePerGbDay = formatRatePerGbDay;
  readonly formatRatePerGbMonth = formatRatePerGbMonth;

  readonly currencySymbol = computed(() => {
    const s = this.settings();
    return resolveCurrencySymbol(s?.currencySymbol || s?.currency);
  });

  readonly usagePercent = computed(() => {
    const currentUsage = this.usage();
    const used = currentUsage?.usedBytes ?? 0;
    const limit = currentUsage?.limitBytes ?? 0;
    if (limit <= 0) {
      return used > 0 ? 100 : 0;
    }
    return Math.min(100, Math.max(0, Math.round((used / limit) * 100)));
  });
}
