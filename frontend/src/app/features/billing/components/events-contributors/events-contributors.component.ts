import { Component, OnInit, DestroyRef, inject, signal, input, effect, untracked, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, debounceTime, distinctUntilChanged } from 'rxjs';
import { BillingApiService, BillingDashboardResponse, ExplorerMediaItemDTO, ActivityLogResponse } from '../../../../core/api/services/billing-api.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { API_BASE_URL } from '../../../../core/config/api.tokens';
import { appendUniqueByKey, normalizeSpringPage } from '../../../../core/utils/pagination.utils';
import { DateRangeSelection } from '../../../../shared/components/date-range-picker/date-range-picker.component';
import { InfiniteScrollTriggerComponent } from '../../../../shared/components/infinite-scroll-trigger/infinite-scroll-trigger.component';
import { EventDetailOverviewComponent } from './event-detail-overview/event-detail-overview.component';
import { EventDetailContributorsComponent } from './event-detail-contributors/event-detail-contributors.component';
import { EventDetailMediaComponent } from './event-detail-media/event-detail-media.component';
import { EventDetailActivityComponent } from './event-detail-activity/event-detail-activity.component';
import { ExplorerMediaDrawerComponent } from '../storage-explorer/explorer-media-drawer/explorer-media-drawer.component';
import { formatBytes, formatCurrency, getMediaUrl, resolveBillingErrorMessage } from '../../utils/billing-format.utils';

type EventItem = BillingDashboardResponse['eventBreakdown'][number];
type ContributorItem = NonNullable<EventItem['contributors']>[number];

@Component({
  selector: 'app-events-contributors',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    RouterLink,
    InfiniteScrollTriggerComponent,
    EventDetailOverviewComponent,
    EventDetailContributorsComponent,
    EventDetailMediaComponent,
    EventDetailActivityComponent,
    ExplorerMediaDrawerComponent,
  ],
  templateUrl: './events-contributors.component.html',
})
export class EventsContributorsComponent implements OnInit {
  private readonly api = inject(BillingApiService);
  private readonly authService = inject(AuthService);
  private readonly apiBaseUrl = inject(API_BASE_URL);
  private readonly destroyRef = inject(DestroyRef);
  private readonly mediaSearchInput$ = new Subject<string>();
  private readonly activitySearchInput$ = new Subject<string>();

  private eventsGen = 0;
  private contributorsGen = 0;
  private mediaGen = 0;
  private activityGen = 0;

  readonly dateRange = input<DateRangeSelection | null>(null);

  readonly isLoading = signal<boolean>(true);
  readonly errorMessage = signal<string | null>(null);
  readonly eventsLoadingMore = signal<boolean>(false);
  readonly events = signal<EventItem[]>([]);
  readonly eventsTotal = signal<number>(0);
  readonly eventsPage = signal<number>(0);
  readonly eventsHasMore = signal<boolean>(false);
  readonly eventsPageSize = 15;
  readonly selectedEventId = signal<string | null>(null);
  readonly activeSubTab = signal<'OVERVIEW' | 'CONTRIBUTORS' | 'MEDIA' | 'ACTIVITY'>('OVERVIEW');

  readonly contributorsLoading = signal<boolean>(false);
  readonly contributorsLoadingMore = signal<boolean>(false);
  readonly eventContributors = signal<ContributorItem[]>([]);
  readonly contributorsTotal = signal<number>(0);
  readonly contributorsPage = signal<number>(0);
  readonly contributorsHasMore = signal<boolean>(false);
  readonly contributorsPageSize = 15;

  readonly eventMediaLoading = signal<boolean>(false);
  readonly eventMediaLoadingMore = signal<boolean>(false);
  readonly eventMediaItems = signal<ExplorerMediaItemDTO[]>([]);
  readonly eventMediaTotal = signal<number>(0);
  readonly eventMediaPage = signal<number>(0);
  readonly eventMediaHasMore = signal<boolean>(false);
  readonly eventMediaPageSize = 20;
  readonly selectedMediaFilter = signal<'ALL' | 'IMAGE' | 'VIDEO' | 'COVER'>('ALL');
  readonly eventMediaSearch = signal<string>('');
  readonly mediaViewMode = signal<'GRID' | 'LIST'>('GRID');
  readonly selectedMediaDetail = signal<ExplorerMediaItemDTO | null>(null);

  readonly eventActivityLoading = signal<boolean>(false);
  readonly eventActivityLoadingMore = signal<boolean>(false);
  readonly eventActivities = signal<ActivityLogResponse['logs']>([]);
  readonly eventActivityTotal = signal<number>(0);
  readonly eventActivityPage = signal<number>(0);
  readonly eventActivityHasMore = signal<boolean>(false);
  readonly eventActivityPageSize = 20;
  readonly selectedActivityFilter = signal<'ALL' | 'UPLOAD' | 'DELETE' | 'COVER'>('ALL');
  readonly eventActivitySearch = signal<string>('');

  readonly formatBytes = formatBytes;
  readonly formatCurrency = formatCurrency;

  getMediaUrl(id: string | null | undefined): string {
    return getMediaUrl(id, this.authService.getToken(), this.apiBaseUrl);
  }

  constructor() {
    effect(() => {
      this.dateRange();
      untracked(() => this.loadEvents(0, false));
    });
  }

  ngOnInit(): void {
    this.mediaSearchInput$
      .pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        const eventId = this.selectedEventId();
        if (eventId && this.activeSubTab() === 'MEDIA') this.loadEventMedia(eventId, 0, false);
      });

    this.activitySearchInput$
      .pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        const eventId = this.selectedEventId();
        if (eventId && this.activeSubTab() === 'ACTIVITY') this.loadEventActivity(eventId, 0, false);
      });
  }

  loadEvents(page = 0, append = false): void {
    const gen = append ? this.eventsGen : ++this.eventsGen;
    if (append) this.eventsLoadingMore.set(true);
    else {
      this.errorMessage.set(null);
      this.isLoading.set(true);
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
        if (append) this.events.update(prev => appendUniqueByKey(prev, normalized.items, e => e.eventId));
        else this.events.set(normalized.items);
        this.eventsPage.set(normalized.pageNumber);
        this.eventsTotal.set(normalized.totalElements);
        this.eventsHasMore.set(normalized.hasMore);

        const currentEvents = this.events();
        if (!append && currentEvents.length > 0) {
          if (!this.selectedEventId() || !currentEvents.some(e => e.eventId === this.selectedEventId())) {
            this.selectedEventId.set(currentEvents[0].eventId);
          }
          this.refreshCurrentSubTab();
        }
        this.isLoading.set(false);
        this.eventsLoadingMore.set(false);
      },
      error: (err) => {
        if (gen !== this.eventsGen) return;
        if (!append) {
          this.errorMessage.set(resolveBillingErrorMessage(err, 'Unable to load events & contributors right now.'));
        }
        this.isLoading.set(false);
        this.eventsLoadingMore.set(false);
      }
    });
  }

  loadMoreEvents(): void {
    if (!this.eventsHasMore() || this.isLoading() || this.eventsLoadingMore()) return;
    this.loadEvents(this.eventsPage() + 1, true);
  }

  selectEvent(id: string): void {
    this.selectedEventId.set(id);
    this.refreshCurrentSubTab();
  }

  setSubTab(tab: 'OVERVIEW' | 'CONTRIBUTORS' | 'MEDIA' | 'ACTIVITY'): void {
    this.activeSubTab.set(tab);
    this.refreshCurrentSubTab();
  }

  setMediaFilter(filter: 'ALL' | 'IMAGE' | 'VIDEO' | 'COVER'): void {
    this.selectedMediaFilter.set(filter);
    const eventId = this.selectedEventId();
    if (eventId) this.loadEventMedia(eventId, 0, false);
  }

  onMediaSearchInput(value: string): void {
    this.eventMediaSearch.set(value);
    this.mediaSearchInput$.next(value.trim());
  }

  setActivityFilter(filter: 'ALL' | 'UPLOAD' | 'DELETE' | 'COVER'): void {
    this.selectedActivityFilter.set(filter);
    const eventId = this.selectedEventId();
    if (eventId) this.loadEventActivity(eventId, 0, false);
  }

  onActivitySearchInput(value: string): void {
    this.eventActivitySearch.set(value);
    this.activitySearchInput$.next(value.trim());
  }

  private refreshCurrentSubTab(): void {
    const eventId = this.selectedEventId();
    if (!eventId) return;
    if (this.activeSubTab() === 'CONTRIBUTORS') this.loadEventContributors(eventId, 0, false);
    else if (this.activeSubTab() === 'MEDIA') this.loadEventMedia(eventId, 0, false);
    else if (this.activeSubTab() === 'ACTIVITY') this.loadEventActivity(eventId, 0, false);
  }

  loadEventContributors(eventId: string, page = 0, append = false): void {
    const gen = append ? this.contributorsGen : ++this.contributorsGen;
    if (append) this.contributorsLoadingMore.set(true);
    else {
      this.contributorsLoading.set(true);
      this.contributorsLoadingMore.set(false);
      this.contributorsPage.set(0);
      this.eventContributors.set([]);
    }

    const range = this.dateRange();
    this.api.getEventContributorsPage(eventId, {
      startDate: range?.startDate,
      endDate: range?.endDate,
      page,
      size: this.contributorsPageSize
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (res) => {
        if (gen !== this.contributorsGen) return;
        const normalized = normalizeSpringPage(res, page, this.contributorsPageSize);
        if (append) this.eventContributors.update(prev => appendUniqueByKey(prev, normalized.items, c => c.userId));
        else this.eventContributors.set(normalized.items);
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
    const eventId = this.selectedEventId();
    if (!eventId || !this.contributorsHasMore() || this.contributorsLoading() || this.contributorsLoadingMore()) return;
    this.loadEventContributors(eventId, this.contributorsPage() + 1, true);
  }

  loadEventMedia(eventId: string, page = 0, append = false): void {
    const gen = append ? this.mediaGen : ++this.mediaGen;
    if (append) this.eventMediaLoadingMore.set(true);
    else {
      this.eventMediaLoading.set(true);
      this.eventMediaLoadingMore.set(false);
      this.eventMediaPage.set(0);
      this.eventMediaItems.set([]);
    }

    const filter = this.selectedMediaFilter();
    const range = this.dateRange();
    this.api.getExplorerItems({
      folderType: 'EVENTS',
      folderRefId: eventId,
      startDate: range?.startDate,
      endDate: range?.endDate,
      page,
      size: this.eventMediaPageSize,
      search: this.eventMediaSearch().trim() || undefined,
      mediaType: filter === 'IMAGE' || filter === 'VIDEO' ? filter : undefined,
      tag: filter === 'COVER' ? 'EVENT_COVER' : (filter === 'IMAGE' || filter === 'VIDEO' ? 'EVENT_MEDIA' : undefined)
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (res) => {
        if (gen !== this.mediaGen) return;
        const normalized = normalizeSpringPage(res, page, this.eventMediaPageSize);
        if (append) this.eventMediaItems.update(prev => appendUniqueByKey(prev, normalized.items, m => m.id));
        else this.eventMediaItems.set(normalized.items);
        this.eventMediaPage.set(normalized.pageNumber);
        this.eventMediaTotal.set(normalized.totalElements);
        this.eventMediaHasMore.set(normalized.hasMore);
        this.eventMediaLoading.set(false);
        this.eventMediaLoadingMore.set(false);
      },
      error: () => {
        if (gen !== this.mediaGen) return;
        this.eventMediaLoading.set(false);
        this.eventMediaLoadingMore.set(false);
      }
    });
  }

  loadMoreEventMedia(): void {
    const eventId = this.selectedEventId();
    if (!eventId || !this.eventMediaHasMore() || this.eventMediaLoading() || this.eventMediaLoadingMore()) return;
    this.loadEventMedia(eventId, this.eventMediaPage() + 1, true);
  }

  loadEventActivity(eventId: string, page = 0, append = false): void {
    const gen = append ? this.activityGen : ++this.activityGen;
    if (append) this.eventActivityLoadingMore.set(true);
    else {
      this.eventActivityLoading.set(true);
      this.eventActivityLoadingMore.set(false);
      this.eventActivityPage.set(0);
      this.eventActivities.set([]);
    }

    const pillMap: Record<'ALL' | 'UPLOAD' | 'DELETE' | 'COVER', string> = {
      ALL: 'EVENTS',
      UPLOAD: 'UPLOADS',
      DELETE: 'DELETIONS',
      COVER: 'EVENT_COVERS',
    };
    const pill = pillMap[this.selectedActivityFilter()];

    const range = this.dateRange();
    this.api.getActivityLogs({
      eventId,
      filterPill: pill,
      search: this.eventActivitySearch().trim() || undefined,
      startDate: range?.startDate,
      endDate: range?.endDate,
      page,
      size: this.eventActivityPageSize
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (res) => {
        if (gen !== this.activityGen) return;
        const incoming = res.logs || [];
        if (append) this.eventActivities.update(prev => appendUniqueByKey(prev, incoming, a => a.id));
        else this.eventActivities.set(incoming);
        const resolvedPages = res.totalPages || 1;
        const resolvedPage = res.currentPage ?? page;
        this.eventActivityPage.set(resolvedPage);
        this.eventActivityTotal.set(res.totalElements ?? incoming.length);
        this.eventActivityHasMore.set(res.hasMore ?? (resolvedPage + 1 < resolvedPages));
        this.eventActivityLoading.set(false);
        this.eventActivityLoadingMore.set(false);
      },
      error: () => {
        if (gen !== this.activityGen) return;
        this.eventActivityLoading.set(false);
        this.eventActivityLoadingMore.set(false);
      }
    });
  }

  loadMoreEventActivity(): void {
    const eventId = this.selectedEventId();
    if (!eventId || !this.eventActivityHasMore() || this.eventActivityLoading() || this.eventActivityLoadingMore()) return;
    this.loadEventActivity(eventId, this.eventActivityPage() + 1, true);
  }

  getSelectedEvent() {
    return this.events().find(e => e.eventId === this.selectedEventId()) || this.events()[0];
  }

  hideOnError(event: Event): void {
    const img = event.target as HTMLElement | null;
    if (img) img.style.display = 'none';
  }
}
