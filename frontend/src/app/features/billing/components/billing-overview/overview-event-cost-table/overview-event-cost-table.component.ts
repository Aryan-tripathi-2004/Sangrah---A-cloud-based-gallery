import { Component, input, output, computed, inject, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { BillingDashboardResponse } from '../../../../../core/api/services/billing-api.service';
import { InfiniteScrollTriggerComponent } from '../../../../../shared/components/infinite-scroll-trigger/infinite-scroll-trigger.component';
import { AuthService } from '../../../../../core/auth/auth.service';
import { API_BASE_URL } from '../../../../../core/config/api.tokens';
import { formatBytes, formatCurrency, getMediaUrl, resolveCurrencySymbol } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-overview-event-cost-table',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block min-w-0' },
  imports: [CommonModule, InfiniteScrollTriggerComponent],
  templateUrl: './overview-event-cost-table.component.html',
})
export class OverviewEventCostTableComponent {
  private readonly authService = inject(AuthService);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  readonly events = input<BillingDashboardResponse['eventBreakdown']>([]);
  readonly isLoading = input<boolean>(false);
  readonly isLoadingMore = input<boolean>(false);
  readonly hasMore = input<boolean>(false);
  readonly totalCount = input<number>(0);
  readonly currency = input<string>('INR');

  readonly viewAllEvents = output<void>();
  readonly loadMore = output<void>();

  readonly currencySymbol = computed(() => resolveCurrencySymbol(this.currency()));
  readonly formatBytes = formatBytes;

  formatCurrency(val: number | null | undefined): string {
    return formatCurrency(val, this.currencySymbol());
  }

  getMediaUrl(id: string | null | undefined): string {
    return getMediaUrl(id, this.authService.getToken(), this.apiBaseUrl);
  }

  hideOnError(event: Event): void {
    const img = event.target as HTMLElement | null;
    if (img) img.style.display = 'none';
  }
}
