import { Component, DestroyRef, PLATFORM_ID, inject, signal, computed, input, output, effect, untracked, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { BillingApiService, BillingDashboardResponse } from '../../../../core/api/services/billing-api.service';
import { appendUniqueByKey, normalizeSpringPage } from '../../../../core/utils/pagination.utils';
import { DateRangeSelection } from '../../../../shared/components/date-range-picker/date-range-picker.component';
import { UiToastService } from '../../../../shared/ui/toast.service';
import { OverviewKpiGridComponent } from './overview-kpi-grid/overview-kpi-grid.component';
import { OverviewEventCostTableComponent } from './overview-event-cost-table/overview-event-cost-table.component';
import { OverviewSummaryRailComponent } from './overview-summary-rail/overview-summary-rail.component';
import { MonochromeDonutChartComponent, DonutChartItem } from '../shared/monochrome-donut-chart/monochrome-donut-chart.component';
import { StorageTrendChartComponent } from '../shared/storage-trend-chart/storage-trend-chart.component';
import { HowBillingWorksModalComponent } from '../shared/how-billing-works-modal/how-billing-works-modal.component';
import { formatBytes, formatCurrency, resolveBillingErrorMessage } from '../../utils/billing-format.utils';

@Component({
  selector: 'app-billing-overview',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block min-w-0' },
  imports: [
    CommonModule,
    OverviewKpiGridComponent,
    OverviewEventCostTableComponent,
    OverviewSummaryRailComponent,
    MonochromeDonutChartComponent,
    StorageTrendChartComponent,
    HowBillingWorksModalComponent,
  ],
  templateUrl: './billing-overview.component.html',
})
export class BillingOverviewComponent {
  private readonly api = inject(BillingApiService);
  private readonly toast = inject(UiToastService);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly destroyRef = inject(DestroyRef);
  private dashboardGen = 0;
  private eventsGen = 0;

  readonly dateRange = input<DateRangeSelection | null>(null);
  readonly navigateTab = output<'overview' | 'explorer' | 'analytics' | 'events' | 'activity' | 'invoices' | 'settings'>();

  readonly isLoading = signal<boolean>(true);
  readonly errorMessage = signal<string | null>(null);
  readonly data = signal<BillingDashboardResponse | null>(null);
  readonly overviewEvents = signal<BillingDashboardResponse['eventBreakdown']>([]);
  readonly eventsLoading = signal<boolean>(true);
  readonly eventsLoadingMore = signal<boolean>(false);
  readonly eventsPage = signal<number>(0);
  readonly eventsTotal = signal<number>(0);
  readonly eventsHasMore = signal<boolean>(false);
  readonly eventsPageSize = 10;
  readonly showHowBillingWorks = signal<boolean>(false);

  readonly activeCurrency = computed(() => {
    const rail = this.data()?.billingRail;
    return rail?.currencySymbol || rail?.currency || 'INR';
  });

  readonly categoryDonutItems = computed<DonutChartItem[]>(() => {
    const items = this.data()?.storageBreakdown || [];
    const colorMap: Record<string, string> = { GALLERY: '#18181b', EVENTS: '#71717a', PROFILE_PICTURES: '#d4d4d8' };
    return items.map(item => ({
      key: item.domain,
      label: item.displayName,
      value: item.bytes || 0,
      color: colorMap[item.domain] || '#71717a',
      rightText: `${formatBytes(item.bytes)} (${item.percentage}%)`,
      subText: formatCurrency(item.cost, this.data()?.billingRail?.currencySymbol),
      extraSubText: item.coversBytes && item.coversBytes > 0 ? `Includes covers: ${formatBytes(item.coversBytes)}` : null,
    }));
  });

  readonly mediaTypeDonutItems = computed<DonutChartItem[]>(() => {
    const d = this.data();
    const mb = d?.mediaTypeBreakdown;
    if (!mb) return [];
    const symbol = d?.billingRail?.currencySymbol;
    return [
      {
        key: 'IMAGE',
        label: 'Images',
        value: mb.imagesBytes || 0,
        color: '#18181b',
        rightText: `${mb.imagesCount || 0} files`,
        subText: `${formatBytes(mb.imagesBytes)} • ${formatCurrency(mb.imagesCost, symbol)}`,
      },
      {
        key: 'VIDEO',
        label: 'Videos',
        value: mb.videosBytes || 0,
        color: '#71717a',
        rightText: `${mb.videosCount || 0} files`,
        subText: `${formatBytes(mb.videosBytes)} • ${formatCurrency(mb.videosCost, symbol)}`,
      },
    ];
  });

  readonly formatBytes = formatBytes;

  constructor() {
    effect(() => {
      this.dateRange();
      untracked(() => this.loadData());
    });
  }

  loadData(): void {
    const gen = ++this.dashboardGen;
    const range = this.dateRange();
    this.isLoading.set(true);
    this.eventsLoading.set(true);
    this.errorMessage.set(null);
    this.api.getComprehensiveDashboard(range?.startDate, range?.endDate)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => {
          if (gen !== this.dashboardGen) return;
          this.data.set(res);
          const allEvents = res.eventBreakdown || [];
          this.eventsPage.set(0);
          this.eventsTotal.set(allEvents.length);
          this.overviewEvents.set(allEvents.slice(0, this.eventsPageSize));
          this.eventsHasMore.set(allEvents.length > this.eventsPageSize);
          this.eventsLoading.set(false);
          this.isLoading.set(false);
        },
        error: (err) => {
          if (gen !== this.dashboardGen) return;
          this.errorMessage.set(resolveBillingErrorMessage(err, 'Unable to load billing overview right now.'));
          this.eventsLoading.set(false);
          this.isLoading.set(false);
        }
      });
  }

  loadOverviewEvents(page = 0, append = false): void {
    const gen = append ? this.eventsGen : ++this.eventsGen;
    if (append) {
      this.eventsLoadingMore.set(true);
    } else {
      this.eventsLoading.set(true);
      this.eventsPage.set(0);
    }

    const range = this.dateRange();
    this.api.getEventBreakdownPage({
      startDate: range?.startDate,
      endDate: range?.endDate,
      page,
      size: this.eventsPageSize
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (res) => {
        if (gen !== this.eventsGen) return;
        const normalized = normalizeSpringPage(res, page, this.eventsPageSize);
        if (append) {
          this.overviewEvents.update(prev => appendUniqueByKey(prev, normalized.items, e => e.eventId));
        } else {
          this.overviewEvents.set(normalized.items);
        }
        this.eventsPage.set(normalized.pageNumber);
        this.eventsTotal.set(normalized.totalElements);
        this.eventsHasMore.set(normalized.hasMore);
        this.eventsLoading.set(false);
        this.eventsLoadingMore.set(false);
      },
      error: () => {
        if (gen !== this.eventsGen) return;
        this.eventsLoading.set(false);
        this.eventsLoadingMore.set(false);
      }
    });
  }

  loadMoreOverviewEvents(): void {
    if (!this.eventsHasMore() || this.eventsLoading() || this.eventsLoadingMore()) return;
    this.loadOverviewEvents(this.eventsPage() + 1, true);
  }

  downloadInvoice(): void {
    if (!this.isBrowser) return;
    const range = this.dateRange();
    this.api.exportCsv(range?.startDate, range?.endDate)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (blob) => {
          const url = window.URL.createObjectURL(blob);
          const a = document.createElement('a');
          a.href = url;
          a.download = `sangrah_billing_report_${new Date().toISOString().slice(0, 10)}.csv`;
          document.body.appendChild(a);
          a.click();
          a.remove();
          window.URL.revokeObjectURL(url);
          this.toast.success('Billing CSV exported.');
        },
        error: (err) => {
          this.toast.error(resolveBillingErrorMessage(err, 'Failed to export billing CSV.'));
        },
      });
  }

  goToTab(tab: 'overview' | 'explorer' | 'analytics' | 'events' | 'activity' | 'invoices' | 'settings'): void {
    this.navigateTab.emit(tab);
  }
}
