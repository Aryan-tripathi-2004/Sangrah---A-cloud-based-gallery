import { Component, OnInit, inject, ChangeDetectionStrategy, signal, computed, DestroyRef } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink, Router, ActivatedRoute } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, of } from 'rxjs';
import { debounceTime, distinctUntilChanged, map, filter, switchMap, catchError } from 'rxjs/operators';
import { BillingApiService } from '../../core/api/services/billing-api.service';
import { EventApiService } from '../../core/api/services/event-api.service';
import { GalleryApiService } from '../../core/api/services/gallery-api.service';
import { AuthService } from '../../core/auth/auth.service';
import { Event, EventAccessStatus, PagedResponse } from '../../core/api/models/api.models';
import { normalizeEventPage } from './event-list.helpers';
import { LayoutComponent } from '../../shared/layout/layout.component';
import { EventAccessRequestComponent } from './components/event-access-request.component';
import { UiEmptyStateComponent } from '../../shared/ui/ui-empty-state.component';
import { ShareModalComponent } from '../../shared/ui/share-modal.component';
import { QrCodeModalComponent } from '../../shared/ui/qr-code-modal.component';
import { ConfirmDialogComponent } from '../../shared/components/confirm-dialog/confirm-dialog.component';
import { PurgeWindowNoticeDialogComponent } from '../../shared/ui/purge-window-notice-dialog.component';
import { UiToastService } from '../../shared/ui/toast.service';
import { extractErrorMessage } from '../../core/errors/api-error.model';
import { isNightlyPurgeWindowError } from '../../core/errors/purge-window.util';
import { formatBytes } from '../billing/utils/billing-format.utils';

export type EventsSidebarScope = 'all' | 'created' | 'deleted';

@Component({
  selector: 'app-events-list',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    FormsModule,
    RouterLink,
    LayoutComponent,
    EventAccessRequestComponent,
    UiEmptyStateComponent,
    ShareModalComponent,
    QrCodeModalComponent,
    ConfirmDialogComponent,
    PurgeWindowNoticeDialogComponent,
  ],
  templateUrl: './events-list.component.html',
})
export class EventsListComponent implements OnInit {
  private readonly eventApi = inject(EventApiService);
  private readonly galleryApi = inject(GalleryApiService);
  private readonly billingApi = inject(BillingApiService);
  private readonly authService = inject(AuthService);
  private readonly toast = inject(UiToastService);
  readonly router = inject(Router);
  private readonly activatedRoute = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);

  private readonly searchInput$ = new Subject<string>();

  readonly currentUser = this.authService.currentUser;
  readonly mobileSidebarOpen = signal<boolean>(false);
  readonly sidebarScope = signal<EventsSidebarScope>('all');
  readonly typeFilter = signal<string>('');
  readonly statusFilter = signal<string>('');
  readonly sortOrder = signal<'newest' | 'oldest'>('newest');
  readonly searchQuery = signal<string>('');

  readonly events = signal<Event[]>([]);
  readonly isLoading = signal<boolean>(true);
  readonly loadError = signal<string | null>(null);
  readonly isLoadingMore = signal<boolean>(false);
  readonly currentPage = signal<number>(0);
  readonly hasMore = signal<boolean>(false);
  readonly totalElements = signal<number>(0);

  readonly storageUsedBytes = signal<number>(0);
  readonly storageLimitBytes = signal<number>(100 * 1024 * 1024 * 1024);
  readonly storagePercent = computed(() => {
    const lim = this.storageLimitBytes() || 100 * 1024 * 1024 * 1024;
    return Math.min(100, Math.round((this.storageUsedBytes() / lim) * 100));
  });

  readonly showRequestModal = signal<boolean>(false);
  readonly pendingRequestEvent = signal<Event | null>(null);
  readonly menuOpenForId = signal<string | null>(null);
  readonly shareEventTarget = signal<Event | null>(null);
  readonly qrEventTarget = signal<Event | null>(null);

  readonly confirmDeleteTarget = signal<{ event: Event; permanent: boolean } | null>(null);
  readonly purgeNotice = signal<{ open: boolean; message: string; resumesAt?: string; retryPermanentEvent?: Event }>({
    open: false,
    message: '',
  });

  ngOnInit(): void {
    this.loadEvents(0, false);
    this.loadStorageOverview();

    this.searchInput$.pipe(
      debounceTime(300),
      distinctUntilChanged(),
      takeUntilDestroyed(this.destroyRef)
    ).subscribe(() => this.loadEvents(0, false));

    this.activatedRoute.queryParamMap
      .pipe(
        map((params) => params.get('requestEventId')),
        filter((reqId): reqId is string => !!reqId),
        switchMap((reqId) =>
          this.eventApi.getEventById(reqId).pipe(
            catchError(() =>
              of<Event>({
                id: reqId,
                ownerUserId: '',
                title: 'Protected Event',
                visibility: 'PROTECTED',
                moderationEnabled: false,
                status: 'ACTIVE',
                createdAt: '',
              })
            )
          )
        ),
        takeUntilDestroyed(this.destroyRef)
      )
      .subscribe((ev) => {
        this.pendingRequestEvent.set(ev);
        this.showRequestModal.set(true);
      });
  }

  private loadStorageOverview(): void {
    this.billingApi.getStorageUsage().pipe(
      catchError(() =>
        this.galleryApi.getStorageUsageGallery().pipe(
          map((g) => ({ usedBytes: g?.totalBytesUsed ?? 0, limitBytes: g?.limitBytes ?? 0 })),
          catchError(() => of(null))
        )
      ),
      takeUntilDestroyed(this.destroyRef)
    ).subscribe((usage) => {
      if (usage) {
        if (typeof usage.usedBytes === 'number' && usage.usedBytes >= 0) {
          this.storageUsedBytes.set(usage.usedBytes);
        }
        if (typeof usage.limitBytes === 'number' && usage.limitBytes > 0) {
          this.storageLimitBytes.set(usage.limitBytes);
        }
      }
    });
  }

  selectScope(scope: EventsSidebarScope): void {
    this.sidebarScope.set(scope);
    this.mobileSidebarOpen.set(false);
    this.menuOpenForId.set(null);
    this.currentPage.set(0);
    this.loadEvents(0, false);
  }

  onSearchInput(value: string): void {
    this.searchQuery.set(value);
    this.searchInput$.next(value);
  }

  onFilterChange(): void {
    this.currentPage.set(0);
    this.loadEvents(0, false);
  }

  loadEvents(page = 0, append = false): void {
    if (append) this.isLoadingMore.set(true);
    else {
      this.isLoading.set(true);
      this.loadError.set(null);
    }

    const scopeMap: Record<EventsSidebarScope, string> = {
      all: 'GLOBAL',
      created: 'MY_EVENTS',
      deleted: 'DELETED',
    };

    const request$ = this.eventApi.getEvents({
      scope: scopeMap[this.sidebarScope()],
      visibility: this.typeFilter() || undefined,
      accessStatus: this.sidebarScope() === 'all' && this.statusFilter() ? this.statusFilter() : undefined,
      search: this.searchQuery().trim() || undefined,
      sort: this.sortOrder(),
      page,
      size: 12,
    });

    request$.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (response: PagedResponse<Event> | Event[]) => {
        const normalized = normalizeEventPage(response, page);

        if (append) {
          this.events.update((prev) => [...prev, ...normalized.events]);
        } else {
          this.events.set(normalized.events);
        }

        this.currentPage.set(page);
        this.totalElements.set(normalized.totalElements);
        this.hasMore.set(normalized.hasMore);

        this.isLoading.set(false);
        this.isLoadingMore.set(false);
      },
      error: (err) => {
        const message = extractErrorMessage(err, 'Unable to load events');
        if (!append) {
          this.events.set([]);
          this.loadError.set(message);
        }
        this.isLoading.set(false);
        this.isLoadingMore.set(false);
        this.toast.error(message);
      },
    });
  }

  loadMore(): void {
    if (!this.hasMore() || this.isLoadingMore() || this.isLoading()) return;
    this.loadEvents(this.currentPage() + 1, true);
  }

  getCoverImageUrl(mediaId: string): string {
    return this.eventApi.getMediaFileUrl(mediaId);
  }

  buildEventShareUrl(ev: Event): string {
    const id = ev.id || ev.eventId;
    if (typeof window !== 'undefined') {
      return `${window.location.origin}/events/${id}`;
    }
    return `/events/${id}`;
  }

  isOwner(ev: Event): boolean {
    const me = this.currentUser();
    return Boolean(me?.id && ev.ownerUserId === me.id) || ev.accessStatus === 'owner';
  }

  viewEventOrRequest(event: Event): void {
    this.menuOpenForId.set(null);
    if (this.sidebarScope() === 'deleted') {
      return;
    }
    const status = (event.accessStatus || 'none').toLowerCase();
    if (event.visibility === 'PROTECTED' && ['none', 'expired', 'revoked', 'rejected'].includes(status)) {
      this.pendingRequestEvent.set({ ...event });
      this.showRequestModal.set(true);
      return;
    }
    this.router.navigate(['/events', event.id]);
  }

  toggleMenu(id: string): void {
    this.menuOpenForId.update((curr) => (curr === id ? null : id));
  }

  requestSoftDelete(event: Event): void {
    this.menuOpenForId.set(null);
    this.confirmDeleteTarget.set({ event, permanent: false });
  }

  requestPermanentDelete(event: Event): void {
    this.menuOpenForId.set(null);
    this.confirmDeleteTarget.set({ event, permanent: true });
  }

  confirmDelete(): void {
    const target = this.confirmDeleteTarget();
    this.confirmDeleteTarget.set(null);
    if (!target) return;

    const { event, permanent } = target;
    const req$ = permanent
      ? this.eventApi.permanentlyDeleteEvent(event.id)
      : this.eventApi.deleteEvent(event.id);

    req$.subscribe({
      next: () => {
        this.events.update((list) => list.filter((e) => e.id !== event.id));
        this.toast.success(
          permanent
            ? `"${event.title}" permanently deleted`
            : `"${event.title}" moved to Deleted Events (recoverable until 11:55 PM IST)`
        );
      },
      error: (err) => {
        const purgeErr = isNightlyPurgeWindowError(err);
        if (purgeErr) {
          this.purgeNotice.set({
            open: true,
            message: purgeErr.message,
            resumesAt: purgeErr.resumesAt,
            retryPermanentEvent: event,
          });
          return;
        }
        this.toast.error(extractErrorMessage(err, 'Failed deleting event'));
      },
    });
  }

  restoreDeletedEvent(event: Event): void {
    this.eventApi.restoreEvent(event.id).subscribe({
      next: () => {
        this.events.update((list) => list.filter((e) => e.id !== event.id));
        this.toast.success(`"${event.title}" and intact media restored`);
      },
      error: (err) => {
        const purgeErr = isNightlyPurgeWindowError(err);
        if (purgeErr) {
          this.purgeNotice.set({
            open: true,
            message: purgeErr.message,
            resumesAt: purgeErr.resumesAt,
          });
          return;
        }
        this.toast.error(extractErrorMessage(err, 'Failed restoring event'));
      },
    });
  }

  closeRequestModal(): void {
    this.showRequestModal.set(false);
    this.pendingRequestEvent.set(null);
  }

  onRequestSubmitted(): void {
    const current = this.pendingRequestEvent();
    if (!current) return;
    const id = current.id || current.eventId;
    this.events.update((list) => list.map((e) => (e.id === id ? { ...e, accessStatus: 'pending' as EventAccessStatus } : e)));
    this.closeRequestModal();
  }

  onRequestWithdrawn(): void {
    const current = this.pendingRequestEvent();
    if (!current) return;
    const id = current.id || current.eventId;
    this.events.update((list) => list.map((e) => (e.id === id ? { ...e, accessStatus: 'none' as EventAccessStatus } : e)));
    this.closeRequestModal();
  }

  formatSize(bytes: number): string {
    return formatBytes(bytes);
  }
}
