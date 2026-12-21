import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  HostListener,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import {
  PendingAccessRequestItem,
  PendingMediaItem,
  PendingMediaUploaderGroup,
  ProcessedRequestItem,
  RequestsSummary,
} from '../../core/api/models/api.models';
import { EventApiService } from '../../core/api/services/event-api.service';
import { extractErrorMessage } from '../../core/errors/api-error.model';
import { PurgeWindowInfo, isNightlyPurgeWindowError } from '../../core/errors/purge-window.util';
import { UserAvatarComponent } from '../../shared/components/user-avatar/user-avatar.component';
import { HoverVideoPreviewDirective } from '../../shared/directives/hover-video-preview.directive';
import { LayoutComponent } from '../../shared/layout/layout.component';
import { PurgeWindowNoticeDialogComponent } from '../../shared/ui/purge-window-notice-dialog.component';
import { UiToastService } from '../../shared/ui/toast.service';
import { UiEmptyStateComponent } from '../../shared/ui/ui-empty-state.component';

interface ReviewContextItem {
  eventId: string;
  eventTitle: string;
  uploaderName: string;
  item: PendingMediaItem;
}

@Component({
  selector: 'app-requests-hub',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    FormsModule,
    RouterLink,
    LayoutComponent,
    HoverVideoPreviewDirective,
    UserAvatarComponent,
    UiEmptyStateComponent,
    PurgeWindowNoticeDialogComponent,
  ],
  templateUrl: './requests-hub.component.html',
})
export class RequestsHubComponent implements OnInit {
  private readonly api = inject(EventApiService);
  private readonly toast = inject(UiToastService);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);

  readonly loading = signal<boolean>(true);
  readonly loadError = signal<string | null>(null);
  readonly activeTab = signal<'access' | 'media' | 'processed'>('access');
  readonly selectedEventId = signal<string>('');
  readonly processedKindFilter = signal<'ALL' | 'ACCESS' | 'MEDIA'>('ALL');

  readonly summary = signal<RequestsSummary>({
    pendingAccessCount: 0,
    pendingMediaCount: 0,
    totalPending: 0,
    processedCount: 0,
  });
  readonly accessFeed = signal<PendingAccessRequestItem[]>([]);
  readonly mediaGroups = signal<PendingMediaUploaderGroup[]>([]);
  readonly processedFeed = signal<ProcessedRequestItem[]>([]);

  // Selection per event+uploader key ("eventId::uploaderId") -> Set<mediaId>
  readonly selectedMediaByGroup = signal<Record<string, Set<string>>>({});

  // Approve access preset state
  readonly approvingAccessId = signal<string | null>(null);
  readonly accessDurationPreset = signal<'FOREVER' | '7_DAYS' | '30_DAYS' | 'UNTIL_DATE'>('FOREVER');
  readonly accessCustomDate = signal<string>('');

  // Reject access modal
  readonly rejectingAccessTarget = signal<PendingAccessRequestItem | null>(null);
  readonly accessRejectReason = signal<string>('');

  // Bulk / group reject media modal (note optional and ONLY when rejecting)
  readonly rejectMediaModal = signal<{ eventId: string; mediaIds: string[] } | null>(null);
  readonly mediaRejectReason = signal<string>('');

  // 5D Dark Review Modal
  readonly reviewItems = signal<ReviewContextItem[]>([]);
  readonly reviewIndex = signal<number>(0);
  readonly reviewRejectMode = signal<boolean>(false);
  readonly reviewRejectReason = signal<string>('');

  readonly busyKey = signal<string | null>(null);
  readonly purgeNotice = signal<PurgeWindowInfo | null>(null);
  readonly minDateStr = signal<string>('');

  readonly eventFilterOptions = computed(() => {
    const map = new Map<string, string>();
    for (const r of this.accessFeed()) {
      if (r.eventId) map.set(r.eventId, r.eventTitle || 'Untitled Event');
    }
    for (const g of this.mediaGroups()) {
      if (g.eventId) map.set(g.eventId, g.eventTitle || 'Untitled Event');
    }
    return Array.from(map.entries()).map(([id, title]) => ({ id, title }));
  });

  readonly filteredAccessFeed = computed(() => {
    const filter = this.selectedEventId();
    const list = this.accessFeed();
    return filter ? list.filter((i) => i.eventId === filter) : list;
  });

  readonly filteredMediaGroups = computed(() => {
    const filter = this.selectedEventId();
    const list = this.mediaGroups();
    return filter ? list.filter((g) => g.eventId === filter) : list;
  });

  readonly totalPendingMediaCount = computed(() =>
    this.filteredMediaGroups().reduce((acc, g) => acc + (g.items?.length ?? g.count ?? 0), 0)
  );

  readonly filteredProcessedFeed = computed(() => {
    const filterEvent = this.selectedEventId();
    const filterKind = this.processedKindFilter();
    return this.processedFeed().filter((item) => {
      if (filterEvent && item.eventId !== filterEvent) return false;
      if (filterKind !== 'ALL' && (item.kind || '').toUpperCase() !== filterKind) return false;
      return true;
    });
  });

  readonly activeReviewItem = computed(() => {
    const items = this.reviewItems();
    const idx = this.reviewIndex();
    return items[idx] || null;
  });

  ngOnInit(): void {
    const d = new Date();
    this.minDateStr.set(
      `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
    );

    const qpEvent = this.route.snapshot.queryParamMap.get('eventId') || '';
    const qpTab = this.route.snapshot.queryParamMap.get('tab');
    if (qpEvent) this.selectedEventId.set(qpEvent);
    if (qpTab === 'media' || qpTab === 'processed' || qpTab === 'access') {
      this.activeTab.set(qpTab);
    }

    this.loadAll();
  }

  @HostListener('document:keydown', ['$event'])
  onKeydown(ev: globalThis.Event): void {
    const keyEv = ev as KeyboardEvent;
    if (!this.activeReviewItem()) return;
    if (keyEv.key === 'Escape') {
      keyEv.preventDefault();
      this.closeReviewModal();
    } else if (keyEv.key === 'ArrowRight') {
      this.nextReviewItem();
    } else if (keyEv.key === 'ArrowLeft') {
      this.prevReviewItem();
    }
  }

  loadAll(): void {
    this.loading.set(true);
    this.loadError.set(null);
    const eventFilter = this.selectedEventId() || undefined;
    let hubError: string | null = null;
    const captureError = (err: unknown) => {
      hubError = hubError || extractErrorMessage(err, 'Failed to load requests.');
    };
    forkJoin({
      summary: this.api.getRequestsSummary().pipe(
        catchError((err) => {
          captureError(err);
          return of({ pendingAccessCount: 0, pendingMediaCount: 0, totalPending: 0, processedCount: 0 });
        })
      ),
      access: this.api.getAccessRequestsFeed(eventFilter).pipe(
        catchError((err) => {
          captureError(err);
          return of([]);
        })
      ),
      media: this.api.getMediaRequestsFeed(eventFilter).pipe(
        catchError((err) => {
          captureError(err);
          return of([]);
        })
      ),
      processed: this.api.getProcessedRequests('ALL').pipe(
        catchError((err) => {
          captureError(err);
          return of([]);
        })
      ),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ summary, access, media, processed }) => {
          this.summary.set(summary);
          this.accessFeed.set(Array.isArray(access) ? access : []);
          this.mediaGroups.set(Array.isArray(media) ? media : []);
          this.processedFeed.set(Array.isArray(processed) ? processed : []);
          this.selectedMediaByGroup.set({});
          if (hubError) {
            this.loadError.set(hubError);
            this.toast.error(hubError);
          }
          this.loading.set(false);
        },
        error: () => {
          this.loading.set(false);
          this.loadError.set('Failed to load requests hub.');
          this.toast.error('Failed to load requests hub.');
        },
      });
  }

  onEventFilterChange(eventId: string): void {
    this.selectedEventId.set(eventId);
  }

  getMediaUrl(eventId: string, mediaId: string): string {
    return this.api.getEventMediaFileUrl(eventId, mediaId);
  }

  isVideo(item: PendingMediaItem): boolean {
    if ((item.mediaType || '').toUpperCase() === 'VIDEO') return true;
    if ((item.mimeType || '').toLowerCase().startsWith('video/')) return true;
    return /\.(mp4|webm|mov|ogg|m4v|mkv)$/i.test(item.fileName || '');
  }

  // --- Access Requests ---

  openApproveAccess(requestId: string): void {
    this.approvingAccessId.set(requestId);
    this.accessDurationPreset.set('FOREVER');
    this.accessCustomDate.set('');
  }

  confirmApproveAccess(req: PendingAccessRequestItem): void {
    const preset = this.accessDurationPreset();
    let payload: { approvalDuration: string; accessExpiresAt?: string } = { approvalDuration: 'FOREVER' };

    if (preset === '7_DAYS' || preset === '30_DAYS') {
      const target = new Date();
      target.setDate(target.getDate() + (preset === '7_DAYS' ? 7 : 30));
      target.setHours(23, 59, 59, 999);
      payload = { approvalDuration: 'UNTIL_DATE', accessExpiresAt: target.toISOString() };
    } else if (preset === 'UNTIL_DATE') {
      if (!this.accessCustomDate()) {
        this.toast.warning('Please pick an expiration date.');
        return;
      }
      const chosen = new Date(this.accessCustomDate());
      chosen.setHours(23, 59, 59, 999);
      payload = { approvalDuration: 'UNTIL_DATE', accessExpiresAt: chosen.toISOString() };
    }

    this.busyKey.set(req.requestId);
    this.api
      .updateAccessRequestStatus(req.eventId, req.requestId, 'APPROVED', payload)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busyKey.set(null);
          this.approvingAccessId.set(null);
          this.toast.success(`Granted ${req.requesterName || 'user'} access to ${req.eventTitle}.`);
          this.loadAll();
        },
        error: (err) => {
          this.busyKey.set(null);
          this.toast.error(extractErrorMessage(err, 'Failed to approve access.'));
        },
      });
  }

  openRejectAccess(req: PendingAccessRequestItem): void {
    this.rejectingAccessTarget.set(req);
    this.accessRejectReason.set('');
  }

  confirmRejectAccess(): void {
    const target = this.rejectingAccessTarget();
    if (!target) return;
    const reason = this.accessRejectReason().trim();
    const details = reason ? { reason } : {};
    this.busyKey.set(target.requestId);

    this.api
      .updateAccessRequestStatus(target.eventId, target.requestId, 'REJECTED', details)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busyKey.set(null);
          this.rejectingAccessTarget.set(null);
          this.accessRejectReason.set('');
          this.toast.info('Access request declined.');
          this.loadAll();
        },
        error: (err) => {
          this.busyKey.set(null);
          this.toast.error(extractErrorMessage(err, 'Failed to decline access request.'));
        },
      });
  }

  // --- Media Group Selection & Moderation ---

  groupKey(group: PendingMediaUploaderGroup): string {
    return `${group.eventId}::${group.uploaderUserId}`;
  }

  selectedIdsForGroup(group: PendingMediaUploaderGroup): string[] {
    const set = this.selectedMediaByGroup()[this.groupKey(group)];
    return set ? Array.from(set) : [];
  }

  isMediaSelected(group: PendingMediaUploaderGroup, mediaId: string): boolean {
    return Boolean(this.selectedMediaByGroup()[this.groupKey(group)]?.has(mediaId));
  }

  toggleMediaSelected(group: PendingMediaUploaderGroup, mediaId: string): void {
    const key = this.groupKey(group);
    this.selectedMediaByGroup.update((prev) => {
      const nextSet = new Set(prev[key] || []);
      if (nextSet.has(mediaId)) nextSet.delete(mediaId);
      else nextSet.add(mediaId);
      return { ...prev, [key]: nextSet };
    });
  }

  toggleSelectAllGroup(group: PendingMediaUploaderGroup): void {
    const key = this.groupKey(group);
    const items = group.items || [];
    const current = this.selectedMediaByGroup()[key] || new Set<string>();
    const allSelected = items.length > 0 && items.every((m) => current.has(m.mediaId));
    this.selectedMediaByGroup.update((prev) => ({
      ...prev,
      [key]: allSelected ? new Set<string>() : new Set<string>(items.map((m) => m.mediaId)),
    }));
  }

  approveMediaBatch(eventId: string, mediaIds: string[]): void {
    if (mediaIds.length === 0) return;
    this.busyKey.set(`batch:${eventId}`);

    this.api
      .bulkModerateMedia(eventId, mediaIds, 'APPROVED')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busyKey.set(null);
          this.toast.success(`Approved ${mediaIds.length} media item(s).`);
          this.loadAll();
        },
        error: (err) => {
          this.busyKey.set(null);
          const purge = isNightlyPurgeWindowError(err);
          if (purge) {
            this.purgeNotice.set(purge);
            return;
          }
          this.toast.error(extractErrorMessage(err, 'Bulk approval failed.'));
        },
      });
  }

  openRejectMediaModal(eventId: string, mediaIds: string[]): void {
    if (mediaIds.length === 0) return;
    this.rejectMediaModal.set({ eventId, mediaIds });
    this.mediaRejectReason.set('');
  }

  confirmRejectMediaModal(): void {
    const modal = this.rejectMediaModal();
    if (!modal) return;
    const reason = this.mediaRejectReason().trim() || undefined;
    this.busyKey.set(`reject:${modal.eventId}`);

    this.api
      .bulkModerateMedia(modal.eventId, modal.mediaIds, 'REJECTED', reason)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busyKey.set(null);
          this.rejectMediaModal.set(null);
          this.mediaRejectReason.set('');
          this.toast.info(`Rejected ${modal.mediaIds.length} media item(s).`);
          this.loadAll();
        },
        error: (err) => {
          this.busyKey.set(null);
          this.toast.error(extractErrorMessage(err, 'Failed to reject selected media.'));
        },
      });
  }

  // --- 5D Dark Review Modal ---

  openReviewModal(group: PendingMediaUploaderGroup, startIndex: number): void {
    const contexts: ReviewContextItem[] = (group.items || []).map((item) => ({
      eventId: group.eventId,
      eventTitle: group.eventTitle,
      uploaderName: group.uploaderName,
      item,
    }));
    this.reviewItems.set(contexts);
    this.reviewIndex.set(Math.max(0, Math.min(startIndex, contexts.length - 1)));
    this.reviewRejectMode.set(false);
    this.reviewRejectReason.set('');
  }

  closeReviewModal(): void {
    this.reviewItems.set([]);
    this.reviewRejectMode.set(false);
    this.reviewRejectReason.set('');
  }

  prevReviewItem(): void {
    this.reviewRejectMode.set(false);
    this.reviewIndex.update((i) => Math.max(0, i - 1));
  }

  nextReviewItem(): void {
    this.reviewRejectMode.set(false);
    const max = this.reviewItems().length - 1;
    this.reviewIndex.update((i) => Math.min(max, i + 1));
  }

  approveActiveReviewItem(): void {
    const current = this.activeReviewItem();
    if (!current) return;
    this.busyKey.set(`review:${current.item.mediaId}`);

    this.api
      .updateEventMediaStatus(current.eventId, current.item.mediaId, 'APPROVED')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busyKey.set(null);
          this.toast.success('Approved media item.');
          this.advanceOrCloseReview(current.item.mediaId);
          this.loadAll();
        },
        error: (err) => {
          this.busyKey.set(null);
          this.toast.error(extractErrorMessage(err, 'Approval failed.'));
        },
      });
  }

  rejectActiveReviewItem(): void {
    const current = this.activeReviewItem();
    if (!current) return;
    const reason = this.reviewRejectReason().trim() || undefined;
    this.busyKey.set(`review:${current.item.mediaId}`);

    this.api
      .updateEventMediaStatus(current.eventId, current.item.mediaId, 'REJECTED', reason)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busyKey.set(null);
          this.reviewRejectMode.set(false);
          this.reviewRejectReason.set('');
          this.toast.info('Rejected media item.');
          this.advanceOrCloseReview(current.item.mediaId);
          this.loadAll();
        },
        error: (err) => {
          this.busyKey.set(null);
          this.toast.error(extractErrorMessage(err, 'Rejection failed.'));
        },
      });
  }

  private advanceOrCloseReview(removedMediaId: string): void {
    const remaining = this.reviewItems().filter((c) => c.item.mediaId !== removedMediaId);
    if (remaining.length === 0) {
      this.closeReviewModal();
    } else {
      this.reviewItems.set(remaining);
      this.reviewIndex.update((idx) => Math.min(idx, remaining.length - 1));
    }
  }
}
