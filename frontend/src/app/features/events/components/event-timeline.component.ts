import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { from, throwError } from 'rxjs';
import { catchError, concatMap, map, toArray } from 'rxjs/operators';
import { MediaItem } from '../../../core/api/models/api.models';
import { EventApiService } from '../../../core/api/services/event-api.service';
import { extractErrorMessage } from '../../../core/errors/api-error.model';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog/confirm-dialog.component';
import {
  BulkDownloadMode,
  FloatingSelectionBarComponent,
} from '../../../shared/components/floating-selection-bar/floating-selection-bar.component';
import { MasonryMediaCardComponent } from '../../../shared/components/masonry-media-card/masonry-media-card.component';
import { MediaDownloadService } from '../../../shared/services/media-download.service';
import { UiToastService } from '../../../shared/ui/toast.service';
import { MediaPreviewModalComponent } from '../../gallery/components/media-preview-modal.component';
import { EventMediaStatus, EventService } from '../event.service';

export type EventMediaTypeFilter = 'all' | 'images' | 'videos';

@Component({
  selector: 'app-event-timeline',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    FormsModule,
    MasonryMediaCardComponent,
    MediaPreviewModalComponent,
    ConfirmDialogComponent,
    FloatingSelectionBarComponent,
  ],
  templateUrl: './event-timeline.component.html',
})
export class EventTimelineComponent implements OnInit {
  readonly eventId = input.required<string>();
  readonly canDelete = input<boolean>(false);
  readonly canUpload = input<boolean>(false);
  readonly uploadRequested = output<void>();

  private readonly eventService = inject(EventService);
  private readonly api = inject(EventApiService);
  private readonly downloadService = inject(MediaDownloadService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly mediaTypeFilter = signal<EventMediaTypeFilter>('all');
  readonly sortBy = signal<'newest' | 'oldest'>('newest');
  readonly searchQuery = signal<string>('');

  readonly previewOpen = signal(false);
  readonly previewMedia = signal<MediaItem | null>(null);
  readonly previewFileUrl = signal<string | null>(null);
  readonly pendingDeleteMediaId = signal<string | null>(null);

  readonly selectionMode = signal(false);
  readonly selectedIds = signal<Set<string>>(new Set());
  readonly selectedCount = computed(() => this.selectedIds().size);
  readonly downloadMode = signal<BulkDownloadMode>('individual');
  readonly bulkBusy = signal(false);
  readonly pendingBulkDeleteIds = signal<string[]>([]);

  readonly approvedMedia = computed(() =>
    this.eventService.eventMedia().filter((m) => m.status === 'APPROVED')
  );

  readonly imageCount = computed(() =>
    this.approvedMedia().filter((m) => !this.isVideo(m)).length
  );

  readonly videoCount = computed(() =>
    this.approvedMedia().filter((m) => this.isVideo(m)).length
  );

  readonly hasActiveFilters = computed(
    () => this.mediaTypeFilter() !== 'all' || this.searchQuery().trim().length > 0
  );

  readonly sortedMedia = computed(() => {
    const q = this.searchQuery().trim().toLowerCase();
    const typeFilter = this.mediaTypeFilter();
    let items = this.approvedMedia();

    if (typeFilter === 'images') {
      items = items.filter((m) => !this.isVideo(m));
    } else if (typeFilter === 'videos') {
      items = items.filter((m) => this.isVideo(m));
    }

    if (q) {
      items = items.filter(
        (m) =>
          (m.fileName || '').toLowerCase().includes(q) ||
          (m.uploaderName || '').toLowerCase().includes(q)
      );
    }
    return [...items].sort((a, b) => {
      const ta = new Date(a.uploadedAt).getTime();
      const tb = new Date(b.uploadedAt).getTime();
      return this.sortBy() === 'newest' ? tb - ta : ta - tb;
    });
  });

  clearFilters(): void {
    this.mediaTypeFilter.set('all');
    this.searchQuery.set('');
  }

  readonly approvedCount = this.eventService.approvedCount;
  readonly hasMore = this.eventService.hasMoreEventMedia;
  readonly isLoading = this.eventService.loading;

  ngOnInit(): void {
    const id = this.eventId();
    if (id && (this.eventService.eventMedia().length === 0 || this.eventService.currentMediaView() !== 'timeline')) {
      this.eventService
        .loadEventMedia(id, 0, 50, false, 'timeline')
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          error: (err) => this.toast.error(extractErrorMessage(err, 'Failed to load event media.')),
        });
    }
  }

  loadMore(): void {
    if (!this.isLoading() && this.hasMore()) {
      this.eventService
        .loadMoreEventMedia(this.eventId(), 'timeline')
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          error: (err) => this.toast.error(extractErrorMessage(err, 'Failed to load more photos.')),
        });
    }
  }

  isVideo(item: EventMediaStatus): boolean {
    if (item.mediaType === 'VIDEO') return true;
    const mime = (item.mimeType || '').toLowerCase();
    if (mime.startsWith('video/')) return true;
    return /\.(mp4|webm|mov|ogg|m4v|mkv|avi)$/i.test(item.fileName || '');
  }

  getMediaUrl(mediaId: string): string {
    return this.api.getEventMediaFileUrl(this.eventId(), mediaId);
  }

  openMediaPreview(media: EventMediaStatus): void {
    const item: MediaItem = {
      id: media.mediaId,
      originalFileName: media.fileName || media.mediaId,
      mimeType: media.mimeType || 'application/octet-stream',
      sizeBytes: media.sizeBytes ?? 0,
      type: this.isVideo(media) ? 'VIDEO' : 'IMAGE',
      checksumSha256: '',
      metadata: {},
      uploadedAt: media.uploadedAt,
    };

    this.previewMedia.set(item);
    this.previewFileUrl.set(this.getMediaUrl(media.mediaId));
    this.previewOpen.set(true);
  }

  closePreview(): void {
    this.previewOpen.set(false);
    this.previewMedia.set(null);
    this.previewFileUrl.set(null);
  }

  promptDelete(ev: MouseEvent, mediaId: string): void {
    ev.stopPropagation();
    this.pendingDeleteMediaId.set(mediaId);
  }

  onDownloadMedia(ev: MouseEvent, media: EventMediaStatus): void {
    ev.stopPropagation();
    const url = this.api.getEventMediaDownloadUrl(this.eventId(), media.mediaId);
    this.downloadService
      .downloadFile(url, media.fileName || 'media')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        error: (err) => this.toast.error(extractErrorMessage(err, 'Failed to download media.')),
      });
  }

  onDeleteFromPreview(item: MediaItem): void {
    this.pendingDeleteMediaId.set(item.id);
  }

  confirmDeleteMedia(): void {
    const mediaId = this.pendingDeleteMediaId();
    if (!mediaId) return;
    this.pendingDeleteMediaId.set(null);

    const id = this.eventId();
    this.api
      .deleteEventMedia(id, mediaId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.removeMediaItemsFromState([mediaId]);
          this.toast.success('Media removed from event.');
        },
        error: (err) => {
          this.toast.error(extractErrorMessage(err, 'Failed to remove media from event.'));
        },
      });
  }

  toggleSelectionMode(): void {
    if (this.selectionMode()) {
      this.clearSelection();
    } else {
      this.selectionMode.set(true);
    }
  }

  toggleSelectItem(mediaId: string): void {
    this.selectedIds.update((curr) => {
      const next = new Set(curr);
      if (next.has(mediaId)) {
        next.delete(mediaId);
      } else {
        next.add(mediaId);
      }
      if (next.size > 0) {
        this.selectionMode.set(true);
      }
      return next;
    });
  }

  selectAllVisible(): void {
    const ids = this.sortedMedia().map((m) => m.mediaId);
    this.selectedIds.set(new Set(ids));
    this.selectionMode.set(true);
  }

  deselectAll(): void {
    this.selectedIds.set(new Set());
  }

  clearSelection(): void {
    this.selectedIds.set(new Set());
    this.selectionMode.set(false);
  }

  onCardClick(media: EventMediaStatus): void {
    if (this.selectionMode()) {
      this.toggleSelectItem(media.mediaId);
      return;
    }
    this.openMediaPreview(media);
  }

  downloadSelected(): void {
    const ids = Array.from(this.selectedIds());
    if (ids.length === 0) return;

    const eventId = this.eventId();
    if (this.downloadMode() === 'zip') {
      this.bulkBusy.set(true);
      this.api
        .bulkDownloadEventMediaZip(eventId, ids)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: (blob) => {
            this.bulkBusy.set(false);
            this.downloadService.saveBlobToDisk(blob, `sangrah-event-${ids.length}.zip`);
            this.toast.success('ZIP download started.');
          },
          error: (err) => {
            this.bulkBusy.set(false);
            this.toast.error(extractErrorMessage(err, 'Failed to download ZIP archive.'));
          },
        });
      return;
    }

    const lookup = new Map(this.approvedMedia().map((m) => [m.mediaId, m]));
    const targets = ids.map((mediaId) => ({
      url: this.api.getEventMediaDownloadUrl(eventId, mediaId),
      fileName: lookup.get(mediaId)?.fileName || `media-${mediaId}`,
    }));

    this.bulkBusy.set(true);
    this.downloadService
      .downloadMultipleFiles(targets)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.bulkBusy.set(false);
          this.toast.success(`Downloaded ${ids.length} file(s).`);
        },
        error: (err) => {
          this.bulkBusy.set(false);
          this.toast.error(extractErrorMessage(err, 'Some event media downloads failed.'));
        },
      });
  }

  promptBulkDelete(): void {
    if (!this.canDelete() || this.bulkBusy()) return;
    const ids = Array.from(this.selectedIds());
    if (ids.length === 0) return;
    this.pendingBulkDeleteIds.set(ids);
  }

  confirmBulkDelete(): void {
    const ids = this.pendingBulkDeleteIds();
    this.pendingBulkDeleteIds.set([]);
    if (ids.length === 0) return;

    const eventId = this.eventId();
    this.bulkBusy.set(true);
    this.api
      .bulkDeleteEventMedia(eventId, ids)
      .pipe(
        catchError((err) => {
          if (err?.status === 404 || err?.status === 405) {
            return from(ids).pipe(
              concatMap((mediaId) => this.api.deleteEventMedia(eventId, mediaId)),
              toArray(),
              map(() => ({ deletedCount: ids.length }))
            );
          }
          return throwError(() => err);
        }),
        takeUntilDestroyed(this.destroyRef)
      )
      .subscribe({
        next: () => {
          this.bulkBusy.set(false);
          this.removeMediaItemsFromState(ids);
          this.clearSelection();
          this.toast.success(
            ids.length === 1 ? 'Media removed from event.' : `Removed ${ids.length} items from event.`
          );
        },
        error: (err) => {
          this.bulkBusy.set(false);
          this.toast.error(extractErrorMessage(err, 'Failed to remove selected media from event.'));
        },
      });
  }

  private removeMediaItemsFromState(mediaIds: readonly string[]): void {
    const removedSet = new Set(mediaIds);
    this.eventService.eventMedia.update((list) => list.filter((m) => !removedSet.has(m.mediaId)));
    if (this.eventService.serverApprovedCount() !== null) {
      this.eventService.serverApprovedCount.update((c) => Math.max(0, (c ?? mediaIds.length) - mediaIds.length));
    }
    const activePreview = this.previewMedia();
    if (activePreview && removedSet.has(activePreview.id)) {
      this.closePreview();
    }
  }
}
