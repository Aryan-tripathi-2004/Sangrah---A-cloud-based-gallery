import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  PLATFORM_ID,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, debounceTime, distinctUntilChanged } from 'rxjs';
import { ActivityLogResponse, BillingApiService } from '../../../../core/api/services/billing-api.service';
import { appendUniqueByKey } from '../../../../core/utils/pagination.utils';
import { DateRangeSelection } from '../../../../shared/components/date-range-picker/date-range-picker.component';
import { UiToastService } from '../../../../shared/ui/toast.service';
import { resolveBillingErrorMessage } from '../../utils/billing-format.utils';
import { ActivityLogTableComponent } from './activity-log-table/activity-log-table.component';
import { ActivitySummaryStripComponent } from './activity-summary-strip/activity-summary-strip.component';

@Component({
  selector: 'app-activity-logs',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block' },
  imports: [CommonModule, ActivitySummaryStripComponent, ActivityLogTableComponent],
  templateUrl: './activity-logs.component.html',
})
export class ActivityLogsComponent implements OnInit {
  private readonly api = inject(BillingApiService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly searchInput$ = new Subject<string>();
  private requestGen = 0;

  readonly dateRange = input<DateRangeSelection | null>(null);

  readonly isLoading = signal<boolean>(true);
  readonly isLoadingMore = signal<boolean>(false);
  readonly isExporting = signal<boolean>(false);
  readonly errorMessage = signal<string | null>(null);

  readonly summary = signal<ActivityLogResponse['summary'] | null>(null);
  readonly logs = signal<ActivityLogResponse['logs']>([]);
  readonly actors = signal<NonNullable<ActivityLogResponse['actors']>>([]);
  readonly totalElements = signal<number>(0);
  readonly hasMore = signal<boolean>(false);

  readonly selectedAction = signal<string>('');
  readonly selectedActorUserId = signal<string>('');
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

  onActionFilterChange(action: string): void {
    this.selectedAction.set(action);
    this.loadLogs(0, false);
  }

  onActorFilterChange(actorUserId: string): void {
    this.selectedActorUserId.set(actorUserId);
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

  exportCsv(): void {
    if (!this.isBrowser || this.isExporting()) return;
    this.isExporting.set(true);
    const range = this.dateRange();

    this.api
      .exportCsv(range?.startDate, range?.endDate)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (blob) => {
          const url = window.URL.createObjectURL(blob);
          const a = document.createElement('a');
          a.href = url;
          a.download = `sangrah_activity_logs_${new Date().toISOString().slice(0, 10)}.csv`;
          document.body.appendChild(a);
          a.click();
          a.remove();
          window.URL.revokeObjectURL(url);
          this.isExporting.set(false);
          this.toast.success('Activity CSV exported.');
        },
        error: (err) => {
          this.isExporting.set(false);
          this.toast.error(resolveBillingErrorMessage(err, 'Failed to export activity CSV.'));
        },
      });
  }

  loadLogs(page = 0, append = false): void {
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
    this.api
      .getActivityLogs({
        filterPill: 'ALL',
        startDate: range?.startDate,
        endDate: range?.endDate,
        page,
        size: this.pageSize(),
        search: this.searchQuery().trim() || undefined,
        action: this.selectedAction() || undefined,
        actorUserId: this.selectedActorUserId() || undefined,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => {
          if (gen !== this.requestGen) return;
          this.summary.set(res?.summary ?? null);
          if (res?.actors && res.actors.length > 0) {
            this.actors.set(res.actors);
          }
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
          this.hasMore.set(res?.hasMore ?? (res?.currentPage ?? page) + 1 < resolvedTotalPages);
          this.isLoading.set(false);
          this.isLoadingMore.set(false);
        },
        error: (err) => {
          if (gen !== this.requestGen) return;
          if (!append) {
            this.errorMessage.set(resolveBillingErrorMessage(err, 'Unable to load activity logs right now.'));
          }
          this.isLoading.set(false);
          this.isLoadingMore.set(false);
        },
      });
  }
}
