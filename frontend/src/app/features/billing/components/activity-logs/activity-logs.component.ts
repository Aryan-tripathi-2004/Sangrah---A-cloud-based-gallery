import { Component, OnInit, DestroyRef, inject, signal, input, effect, untracked, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, debounceTime, distinctUntilChanged } from 'rxjs';
import { ActivityLogResponse, BillingApiService } from '../../../../core/api/services/billing-api.service';
import { appendUniqueByKey } from '../../../../core/utils/pagination.utils';
import { DateRangeSelection } from '../../../../shared/components/date-range-picker/date-range-picker.component';
import { resolveBillingErrorMessage } from '../../utils/billing-format.utils';
import { ActivityFilterPill, ActivitySummaryStripComponent } from './activity-summary-strip/activity-summary-strip.component';
import { ActivityLogTableComponent } from './activity-log-table/activity-log-table.component';

@Component({
  selector: 'app-activity-logs',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, ActivitySummaryStripComponent, ActivityLogTableComponent],
  templateUrl: './activity-logs.component.html',
})
export class ActivityLogsComponent implements OnInit {
  private readonly api = inject(BillingApiService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly searchInput$ = new Subject<string>();
  private requestGen = 0;

  readonly dateRange = input<DateRangeSelection | null>(null);

  readonly isLoading = signal<boolean>(true);
  readonly isLoadingMore = signal<boolean>(false);
  readonly errorMessage = signal<string | null>(null);
  readonly summary = signal<ActivityLogResponse['summary'] | null>(null);
  readonly logs = signal<ActivityLogResponse['logs']>([]);
  readonly totalElements = signal<number>(0);
  readonly totalPages = signal<number>(1);
  readonly hasMore = signal<boolean>(false);

  readonly selectedPill = signal<ActivityFilterPill>('ALL');
  readonly searchQuery = signal<string>('');
  readonly currentPage = signal<number>(0);
  readonly pageSize = signal<number>(20);

  constructor() {
    effect(() => {
      this.dateRange();
      untracked(() => this.loadLogs(0, false));
    });
  }

  ngOnInit(): void {
    this.searchInput$
      .pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        this.loadLogs(0, false);
      });
  }

  setPill(pill: ActivityFilterPill): void {
    this.selectedPill.set(pill);
    this.loadLogs(0, false);
  }

  onSearchInput(value: string): void {
    this.searchQuery.set(value);
    this.searchInput$.next(value.trim());
  }

  onSearch(): void {
    this.loadLogs(0, false);
  }

  loadMore(): void {
    if (!this.hasMore() || this.isLoading() || this.isLoadingMore()) {
      return;
    }
    this.loadLogs(this.currentPage() + 1, true);
  }

  loadLogs(page: number = 0, append: boolean = false): void {
    const gen = append ? this.requestGen : ++this.requestGen;
    this.errorMessage.set(null);
    if (append) {
      this.isLoadingMore.set(true);
    } else {
      this.isLoading.set(true);
      this.isLoadingMore.set(false);
      this.currentPage.set(0);
      this.logs.set([]);
    }

    const range = this.dateRange();
    this.api.getActivityLogs({
      filterPill: this.selectedPill(),
      startDate: range?.startDate,
      endDate: range?.endDate,
      page,
      size: this.pageSize(),
      search: this.searchQuery()
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (res) => {
        if (gen !== this.requestGen) {
          return;
        }
        this.summary.set(res?.summary ?? null);
        const incoming = res?.logs || [];
        if (append) {
          this.logs.update((prev) => appendUniqueByKey(prev, incoming, (item) => item.id));
        } else {
          this.logs.set(incoming);
        }
        const resolvedTotal = res?.totalElements ?? incoming.length;
        const resolvedTotalPages = res?.totalPages || 1;
        this.currentPage.set(res?.currentPage ?? page);
        this.totalElements.set(resolvedTotal);
        this.totalPages.set(resolvedTotalPages);
        this.hasMore.set(res?.hasMore ?? ((res?.currentPage ?? page) + 1 < resolvedTotalPages));
        this.isLoading.set(false);
        this.isLoadingMore.set(false);
      },
      error: (err) => {
        if (gen !== this.requestGen) {
          return;
        }
        if (!append) {
          this.errorMessage.set(resolveBillingErrorMessage(err, 'Unable to load activity logs right now.'));
        }
        this.isLoading.set(false);
        this.isLoadingMore.set(false);
      }
    });
  }
}
