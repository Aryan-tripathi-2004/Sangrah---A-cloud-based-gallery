import {
  Component,
  OnInit,
  inject,
  ChangeDetectionStrategy,
  signal,
  computed,
  DestroyRef,
  PLATFORM_ID,
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';
import { LayoutComponent } from '../../shared/layout/layout.component';
import { TimelineViewComponent } from './components/timeline-view.component';
import { MediaItemComponent } from './components/media-item.component';
import { MediaPreviewModalComponent } from './components/media-preview-modal.component';
import { GalleryService } from './gallery.service';
import { GalleryApiService } from '../../core/api/services/gallery-api.service';
import { MediaItem } from '../../core/api/models/api.models';
import { UiToastService } from '../../shared/ui/toast.service';
import { UiEmptyStateComponent } from '../../shared/ui/ui-empty-state.component';
import { UploadModalComponent } from '../../shared/ui/upload-modal.component';
import { ShareModalComponent } from '../../shared/ui/share-modal.component';
import { ConfirmDialogComponent } from '../../shared/components/confirm-dialog/confirm-dialog.component';
import { FloatingSelectionBarComponent } from '../../shared/components/floating-selection-bar/floating-selection-bar.component';
import { MediaDownloadService } from '../../shared/services/media-download.service';
import { PurgeWindowNoticeDialogComponent } from '../../shared/ui/purge-window-notice-dialog.component';
import {
  DateRangePickerComponent,
  DateRangeSelection,
  createDefaultDateRange,
} from '../../shared/components/date-range-picker/date-range-picker.component';
import { formatBytes } from '../billing/utils/billing-format.utils';
import { extractErrorMessage } from '../../core/errors/api-error.model';
import { isNightlyPurgeWindowError } from '../../core/errors/purge-window.util';

export type GallerySidebarFilter = 'all' | 'photos' | 'videos' | 'favorites' | 'trash';
export type GalleryViewTab = 'all-media' | 'daily' | 'monthly' | 'yearly';

@Component({
  selector: 'app-gallery-page',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    FormsModule,
    LayoutComponent,
    TimelineViewComponent,
    MediaItemComponent,
    MediaPreviewModalComponent,
    UiEmptyStateComponent,
    UploadModalComponent,
    ShareModalComponent,
    ConfirmDialogComponent,
    FloatingSelectionBarComponent,
    PurgeWindowNoticeDialogComponent,
    DateRangePickerComponent,
  ],
  templateUrl: './gallery-page.component.html',
})
export class GalleryPageComponent implements OnInit {
  public readonly gallery = inject(GalleryService);
  private readonly galleryApi = inject(GalleryApiService);
  private readonly downloadService = inject(MediaDownloadService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  readonly mobileSidebarOpen = signal<boolean>(false);
  readonly sidebarFilter = signal<GallerySidebarFilter>('all');
  readonly activeView = signal<GalleryViewTab>('all-media');
  readonly sortOrder = signal<'newest' | 'oldest'>('newest');
  readonly customRangeEnabled = signal<boolean>(false);
  readonly dateRange = signal<DateRangeSelection>(createDefaultDateRange('THIS_MONTH'));

  readonly uploadModalOpen = signal<boolean>(false);
  readonly isPreviewOpen = signal<boolean>(false);
  readonly selectedMedia = signal<MediaItem | null>(null);
  readonly shareTargetMedia = signal<MediaItem | null>(null);

  readonly selectionMode = signal<boolean>(false);
  readonly selectedIds = signal<Set<string>>(new Set());
  readonly downloadMode = signal<'individual' | 'zip'>('individual');
  readonly bulkBusy = signal<boolean>(false);

  readonly confirmTrashOpen = signal<boolean>(false);
  readonly pendingTrashIds = signal<string[]>([]);
  readonly confirmPermanentOpen = signal<boolean>(false);
  readonly pendingPermanentIds = signal<string[]>([]);
  readonly purgeNotice = signal<{ open: boolean; message: string; resumesAt?: string; retryPermanentIds?: string[] }>({
    open: false,
    message: '',
  });

  readonly counts = this.gallery.counts;
  readonly storageUsage = this.gallery.storageUsage;
  readonly quotaLimitBytes = this.gallery.quotaLimitBytes;
  readonly mediaItems = this.gallery.mediaList;

  readonly typeParam = computed<string | undefined>(() => {
    const f = this.sidebarFilter();
    if (f === 'photos') return 'IMAGE';
    if (f === 'videos') return 'VIDEO';
    return undefined;
  });

  readonly favoritesParam = computed<boolean | undefined>(() =>
    this.sidebarFilter() === 'favorites' ? true : undefined
  );

  readonly isTrashView = computed(() => this.sidebarFilter() === 'trash');

  readonly storagePercent = computed(() => {
    const used = this.storageUsage()?.totalBytesUsed || 0;
    const limit = this.quotaLimitBytes() || 100 * 1024 * 1024 * 1024;
    return Math.min(100, Math.round((used / limit) * 100));
  });

  readonly selectedCount = computed(() => this.selectedIds().size);

  readonly visibleMediaIds = computed<string[]>(() => {
    if (this.activeView() === 'all-media' || this.isTrashView()) {
      return this.mediaItems().map((m) => m.id);
    }
    return this.gallery.timelineGroups().flatMap((g) => g.items.map((m) => m.id));
  });

  ngOnInit(): void {
    this.refreshAll();
  }

  readonly loadError = signal<string | null>(null);

  refreshAll(): void {
    this.gallery.loadCounts().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      error: () => undefined,
    });
    this.gallery.loadStorageUsage().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      error: () => undefined,
    });
    this.loadCurrentMediaGrid(0);
  }

  selectSidebar(filter: GallerySidebarFilter): void {
    this.sidebarFilter.set(filter);
    this.mobileSidebarOpen.set(false);
    this.clearSelection();
    if (filter === 'trash') {
      this.activeView.set('all-media');
    }
    this.loadCurrentMediaGrid(0);
  }

  selectView(view: GalleryViewTab): void {
    this.activeView.set(view);
    if (view === 'all-media') {
      this.loadCurrentMediaGrid(0);
    }
  }

  onDateRangeSelected(range: DateRangeSelection): void {
    this.dateRange.set(range);
    this.customRangeEnabled.set(true);
    this.loadCurrentMediaGrid(0);
  }

  clearDateRangeFilter(): void {
    this.customRangeEnabled.set(false);
    this.loadCurrentMediaGrid(0);
  }

  onSortChange(sort: 'newest' | 'oldest'): void {
    this.sortOrder.set(sort);
    this.loadCurrentMediaGrid(0);
  }

  loadCurrentMediaGrid(page = 0): void {
    if (this.activeView() !== 'all-media' && !this.isTrashView()) {
      return;
    }
    this.loadError.set(null);
    const range = this.customRangeEnabled() ? this.dateRange() : null;
    this.gallery.loadMediaList(page, 50, {
      type: this.typeParam(),
      favoritesOnly: this.favoritesParam(),
      trashed: this.isTrashView(),
      startDate: range?.startDate,
      endDate: range?.endDate,
      sort: this.sortOrder(),
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => this.loadError.set(null),
      error: (err) => {
        const message = extractErrorMessage(err, 'Failed to load gallery items');
        this.loadError.set(message);
        this.toast.error(message);
      },
    });
  }

  onUploadsFinished(count: number): void {
    if (count > 0) {
      this.refreshAll();
      if (this.activeView() !== 'all-media') {
        const view = this.activeView() === 'daily' || this.activeView() === 'monthly' || this.activeView() === 'yearly'
          ? this.activeView() as 'daily' | 'monthly' | 'yearly'
          : 'monthly';
        this.gallery.loadTimeline(view, 0, 10, {
          type: this.typeParam(),
          favoritesOnly: this.favoritesParam(),
        }).subscribe();
      }
    }
  }

  onMediaPreview(media: MediaItem): void {
    this.selectedMedia.set(media);
    this.isPreviewOpen.set(true);
  }

  closePreview(): void {
    this.isPreviewOpen.set(false);
    this.selectedMedia.set(null);
  }

  onMediaUpdated(updated: MediaItem): void {
    this.gallery.updateItemInMemory(updated);
    this.selectedMedia.set(updated);
    this.gallery.loadCounts().subscribe();
  }

  onToggleFavorite(media: MediaItem): void {
    const nextVal = !media.isFavorite;
    this.galleryApi.updateGalleryMedia(media.id, { isFavorite: nextVal }).subscribe({
      next: (updated) => {
        this.gallery.updateItemInMemory(updated);
        this.gallery.loadCounts().subscribe();
        this.toast.success(nextVal ? 'Added to favorites' : 'Removed from favorites');
      },
      error: (err) => this.toast.error(extractErrorMessage(err, 'Failed updating favorite status')),
    });
  }

  onDeleteMedia(mediaId: string): void {
    this.promptTrashDelete([mediaId]);
  }

  onRestoreMedia(mediaId: string): void {
    this.galleryApi.restoreGalleryMedia(mediaId).subscribe({
      next: () => {
        this.closePreview();
        this.refreshAll();
        this.toast.success('Restored to Gallery');
      },
      error: (err) => this.handlePurgeOrToastError(err, 'Failed to restore item'),
    });
  }

  promptTrashDelete(ids: string[]): void {
    if (!ids.length) return;
    this.pendingTrashIds.set(ids);
    this.confirmTrashOpen.set(true);
  }

  cancelTrashDelete(): void {
    this.confirmTrashOpen.set(false);
    this.pendingTrashIds.set([]);
  }

  confirmTrashDelete(): void {
    const ids = this.pendingTrashIds();
    this.cancelTrashDelete();
    if (!ids.length) return;

    this.bulkBusy.set(true);
    const isSingle = ids.length === 1;
    const req$: Observable<unknown> = isSingle
      ? this.gallery.deleteMedia(ids[0])
      : this.galleryApi.bulkDelete(ids);

    req$.subscribe({
      next: () => {
        this.bulkBusy.set(false);
        this.closePreview();
        if (this.selectionMode()) {
          this.clearSelection();
        }
        if (isSingle) {
          this.gallery.loadStorageUsage().subscribe({ error: () => undefined });
        } else {
          this.refreshAll();
        }
        this.toast.success(isSingle ? 'Moved item to Trash' : `${ids.length} item(s) moved to Trash`);
      },
      error: (err) => {
        this.bulkBusy.set(false);
        this.handlePurgeOrToastError(err, isSingle ? 'Failed moving media to Trash' : 'Bulk delete failed', ids);
      },
    });
  }

  private handlePurgeOrToastError(err: unknown, fallbackMessage: string, retryPermanentIds?: string[]): void {
    const purgeErr = isNightlyPurgeWindowError(err);
    if (purgeErr) {
      this.purgeNotice.set({
        open: true,
        message: purgeErr.message,
        resumesAt: purgeErr.resumesAt,
        ...(retryPermanentIds?.length ? { retryPermanentIds } : {}),
      });
      return;
    }
    this.toast.error(extractErrorMessage(err, fallbackMessage));
  }

  promptPermanentDelete(ids: string[]): void {
    if (!ids.length) return;
    this.pendingPermanentIds.set(ids);
    this.confirmPermanentOpen.set(true);
  }

  confirmPermanentDelete(): void {
    const ids = this.pendingPermanentIds();
    this.confirmPermanentOpen.set(false);
    if (!ids.length) return;
    this.bulkBusy.set(true);

    const req$: Observable<unknown> = ids.length === 1
      ? this.galleryApi.permanentlyDeleteGalleryMedia(ids[0])
      : this.galleryApi.bulkPermanentDelete(ids);

    req$.subscribe({
      next: () => {
        this.bulkBusy.set(false);
        this.clearSelection();
        this.closePreview();
        this.refreshAll();
        this.toast.success(ids.length === 1 ? 'Permanently deleted' : `${ids.length} items permanently deleted`);
      },
      error: (err: unknown) => {
        this.bulkBusy.set(false);
        this.toast.error(extractErrorMessage(err, 'Permanent deletion failed'));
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

  toggleSelectItem(id: string): void {
    this.selectedIds.update((curr) => {
      const next = new Set(curr);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      if (next.size > 0) this.selectionMode.set(true);
      return next;
    });
  }

  selectAllVisible(): void {
    const ids = this.visibleMediaIds();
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

  bulkFavoriteSelected(isFavorite: boolean): void {
    const ids = Array.from(this.selectedIds());
    if (!ids.length) return;
    this.bulkBusy.set(true);
    this.galleryApi.bulkFavorite(ids, isFavorite).subscribe({
      next: () => {
        this.bulkBusy.set(false);
        this.clearSelection();
        this.refreshAll();
        this.toast.success(isFavorite ? 'Added selected to Favorites' : 'Removed selected from Favorites');
      },
      error: (err) => {
        this.bulkBusy.set(false);
        this.toast.error(extractErrorMessage(err, 'Failed updating favorites'));
      },
    });
  }

  bulkTrashSelected(): void {
    this.promptTrashDelete(Array.from(this.selectedIds()));
  }

  bulkRestoreSelected(): void {
    const ids = Array.from(this.selectedIds());
    if (!ids.length) return;
    this.bulkBusy.set(true);
    this.galleryApi.bulkRestore(ids).subscribe({
      next: () => {
        this.bulkBusy.set(false);
        this.clearSelection();
        this.refreshAll();
        this.toast.success(`${ids.length} item(s) restored`);
      },
      error: (err) => {
        this.bulkBusy.set(false);
        this.handlePurgeOrToastError(err, 'Bulk restore failed');
      },
    });
  }

  downloadSelected(): void {
    const ids = Array.from(this.selectedIds());
    if (!ids.length || !this.isBrowser) return;

    if (this.downloadMode() === 'zip') {
      this.bulkBusy.set(true);
      this.galleryApi.bulkDownloadZip(ids).subscribe({
        next: (blob) => {
          this.bulkBusy.set(false);
          this.downloadService.saveBlobToDisk(blob, `sangrah-gallery-${ids.length}.zip`);
          this.toast.success('ZIP download started');
        },
        error: (err) => {
          this.bulkBusy.set(false);
          this.toast.error(extractErrorMessage(err, 'ZIP download failed'));
        },
      });
      return;
    }

    const activeItems =
      this.activeView() === 'all-media' || this.isTrashView()
        ? this.mediaItems()
        : this.gallery.timelineGroups().flatMap((g) => g.items);
    const lookup = new Map(activeItems.map((m) => [m.id, m]));
    const targets = ids.map((id) => ({
      url: this.galleryApi.getGalleryMediaDownloadUrl(id),
      fileName: lookup.get(id)?.originalFileName || `media-${id}`,
    }));

    this.bulkBusy.set(true);
    this.downloadService
      .downloadMultipleFiles(targets)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.bulkBusy.set(false);
          this.toast.success(`Downloaded ${ids.length} file(s)`);
        },
        error: (err) => {
          this.bulkBusy.set(false);
          this.toast.error(extractErrorMessage(err, 'Some downloads could not be completed.'));
        },
      });
  }

  formatSize(bytes: number): string {
    return formatBytes(bytes);
  }

  selectedIdsArray(): string[] {
    return Array.from(this.selectedIds());
  }

  nextMediaPage(): number {
    return Math.floor(this.mediaItems().length / 50);
  }
}
