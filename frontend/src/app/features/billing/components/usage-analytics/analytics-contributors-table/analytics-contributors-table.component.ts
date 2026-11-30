import { Component, input, output, computed, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { UsageAnalyticsResponse } from '../../../../../core/api/services/billing-api.service';
import { InfiniteScrollTriggerComponent } from '../../../../../shared/components/infinite-scroll-trigger/infinite-scroll-trigger.component';
import { UserAvatarComponent } from '../../../../../shared/components/user-avatar/user-avatar.component';
import { formatBytes, formatCurrency, resolveCurrencySymbol } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-analytics-contributors-table',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block min-w-0' },
  imports: [CommonModule, InfiniteScrollTriggerComponent, UserAvatarComponent],
  templateUrl: './analytics-contributors-table.component.html',
})
export class AnalyticsContributorsTableComponent {
  readonly contributors = input<UsageAnalyticsResponse['contributors']>([]);
  readonly isLoading = input<boolean>(false);
  readonly isLoadingMore = input<boolean>(false);
  readonly hasMore = input<boolean>(false);
  readonly totalCount = input<number>(0);
  readonly currency = input<string>('INR');

  readonly loadMore = output<void>();

  readonly currencySymbol = computed(() => resolveCurrencySymbol(this.currency()));
  readonly formatBytes = formatBytes;

  formatCurrency(amount: number | null | undefined): string {
    return formatCurrency(amount, this.currencySymbol());
  }
}
