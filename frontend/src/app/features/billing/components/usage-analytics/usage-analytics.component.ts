import { Component, OnInit, DestroyRef, inject, signal, computed, input, effect, untracked, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { BillingApiService, StripeConfigResponse, UsageAnalyticsResponse } from '../../../../core/api/services/billing-api.service';
import { appendUniqueByKey, normalizeSpringPage } from '../../../../core/utils/pagination.utils';
import { DateRangeSelection } from '../../../../shared/components/date-range-picker/date-range-picker.component';
import { StorageTrendChartComponent, AnalyticsMetricTab } from '../shared/storage-trend-chart/storage-trend-chart.component';
import { AnalyticsKpiGridComponent } from './analytics-kpi-grid/analytics-kpi-grid.component';
import { AnalyticsContributorsTableComponent } from './analytics-contributors-table/analytics-contributors-table.component';
import { formatBytes, formatRatePerGbDay, resolveBillingErrorMessage, resolveCurrencySymbol } from '../../utils/billing-format.utils';

@Component({
  selector: 'app-usage-analytics',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    StorageTrendChartComponent,
    AnalyticsKpiGridComponent,
    AnalyticsContributorsTableComponent,
  ],
  templateUrl: './usage-analytics.component.html',
})
export class UsageAnalyticsComponent implements OnInit {
  private readonly api = inject(BillingApiService);
  private readonly destroyRef = inject(DestroyRef);
  private analyticsGen = 0;
  private contributorsGen = 0;

  readonly dateRange = input<DateRangeSelection | null>(null);

  readonly isLoading = signal<boolean>(true);
  readonly errorMessage = signal<string | null>(null);
  readonly data = signal<UsageAnalyticsResponse | null>(null);
  readonly stripeConfig = signal<StripeConfigResponse | null>(null);
  readonly currency = computed(() =>
    resolveCurrencySymbol(this.stripeConfig()?.currencySymbol || this.stripeConfig()?.currency)
  );
  readonly dailyRate = computed(() => this.stripeConfig()?.storageRatePerGbDay ?? 0.033);
  readonly formattedDailyRate = computed(() => formatRatePerGbDay(this.dailyRate(), this.currency()));
  readonly contributors = signal<UsageAnalyticsResponse['contributors']>([]);
  readonly contributorsLoading = signal<boolean>(true);
  readonly contributorsLoadingMore = signal<boolean>(false);
  readonly contributorsPage = signal<number>(0);
  readonly contributorsTotal = signal<number>(0);
  readonly contributorsHasMore = signal<boolean>(false);
  readonly contributorsPageSize = 15;
  readonly activeTab = signal<AnalyticsMetricTab>('STORAGE');

  readonly tabs: ReadonlyArray<{ id: AnalyticsMetricTab; label: string }> = [
    { id: 'STORAGE', label: 'Storage' },
    { id: 'COST', label: 'Cost' },
    { id: 'UPLOADS_DELETIONS', label: 'Uploads & Deletions' },
    { id: 'FILES', label: 'Files' },
    { id: 'CONTRIBUTORS', label: 'Contributors' },
  ];

  readonly formatBytes = formatBytes;

  constructor() {
    effect(() => {
      this.dateRange();
      untracked(() => this.loadData());
    });
  }

  ngOnInit(): void {
    this.api.getStripeConfig()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (cfg) => this.stripeConfig.set(cfg),
        error: () => {},
      });
  }

  setTab(tab: AnalyticsMetricTab): void {
    if (this.activeTab() === tab) return;
    this.activeTab.set(tab);
    if (!this.data() && !this.isLoading()) {
      this.loadData();
    }
  }

  onTabKeydown(event: KeyboardEvent, currentIndex: number): void {
    const count = this.tabs.length;
    let nextIndex = -1;
    if (event.key === 'ArrowRight') nextIndex = (currentIndex + 1) % count;
    else if (event.key === 'ArrowLeft') nextIndex = (currentIndex - 1 + count) % count;
    else if (event.key === 'Home') nextIndex = 0;
    else if (event.key === 'End') nextIndex = count - 1;
    if (nextIndex === -1) return;

    event.preventDefault();
    const targetTab = this.tabs[nextIndex];
    this.setTab(targetTab.id);
    const tablist = (event.currentTarget as HTMLElement | null)?.parentElement;
    const buttons = tablist?.querySelectorAll<HTMLButtonElement>('[role="tab"]');
    const targetButton = buttons?.[nextIndex];
    targetButton?.focus();
    targetButton?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
  }

  get chartTitle(): string {
    switch (this.activeTab()) {
      case 'COST': return 'Estimated Daily Cost Trend';
      case 'UPLOADS_DELETIONS': return 'Uploads vs Deletions Trend';
      case 'FILES': return 'Active Files Count Trend';
      case 'CONTRIBUTORS': return 'Contributor Storage Distribution';
      default: return 'Storage Growth Trend';
    }
  }

  loadData(): void {
    const gen = ++this.analyticsGen;
    const range = this.dateRange();
    this.isLoading.set(true);
    this.contributorsLoading.set(true);
    this.errorMessage.set(null);
    this.api.getAnalytics(this.activeTab(), range?.startDate, range?.endDate)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => {
          if (gen !== this.analyticsGen) return;
          this.data.set(res);
          const allContributors = res.contributors || [];
          this.contributorsPage.set(0);
          this.contributorsTotal.set(allContributors.length);
          this.contributors.set(allContributors.slice(0, this.contributorsPageSize));
          this.contributorsHasMore.set(allContributors.length > this.contributorsPageSize);
          this.contributorsLoading.set(false);
          this.isLoading.set(false);
        },
        error: (err) => {
          if (gen !== this.analyticsGen) return;
          this.errorMessage.set(resolveBillingErrorMessage(err, 'Unable to load usage analytics right now.'));
          this.contributorsLoading.set(false);
          this.isLoading.set(false);
        }
      });
  }

  loadContributors(page = 0, append = false): void {
    const gen = append ? this.contributorsGen : ++this.contributorsGen;
    if (append) this.contributorsLoadingMore.set(true);
    else {
      this.contributorsLoading.set(true);
      this.contributorsPage.set(0);
    }

    const range = this.dateRange();
    this.api.getAnalyticsContributorsPage({
      startDate: range?.startDate,
      endDate: range?.endDate,
      page,
      size: this.contributorsPageSize
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (res) => {
        if (gen !== this.contributorsGen) return;
        const normalized = normalizeSpringPage(res, page, this.contributorsPageSize);
        if (append) {
          this.contributors.update(prev => appendUniqueByKey(prev, normalized.items, c => c.contributorUserId));
        } else {
          this.contributors.set(normalized.items);
        }
        this.contributorsPage.set(normalized.pageNumber);
        this.contributorsTotal.set(normalized.totalElements);
        this.contributorsHasMore.set(normalized.hasMore);
        this.contributorsLoading.set(false);
        this.contributorsLoadingMore.set(false);
      },
      error: () => {
        if (gen !== this.contributorsGen) return;
        this.contributorsLoading.set(false);
        this.contributorsLoadingMore.set(false);
      }
    });
  }

  loadMoreContributors(): void {
    if (!this.contributorsHasMore() || this.contributorsLoading() || this.contributorsLoadingMore()) return;
    this.loadContributors(this.contributorsPage() + 1, true);
  }
}
