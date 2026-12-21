import { Component, OnInit, DestroyRef, inject, signal, input, effect, untracked, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, debounceTime, distinctUntilChanged } from 'rxjs';
import { BillingApiService, ExplorerMediaItemDTO, StorageExplorerOverviewResponse } from '../../../../core/api/services/billing-api.service';
import { appendUniqueByKey, normalizeSpringPage } from '../../../../core/utils/pagination.utils';
import { DateRangeSelection } from '../../../../shared/components/date-range-picker/date-range-picker.component';
import { ConfirmDialogComponent } from '../../../../shared/components/confirm-dialog/confirm-dialog.component';
import { ExplorerFolderTreeComponent, SelectedFolder } from './explorer-folder-tree/explorer-folder-tree.component';
import { ExplorerFilterPopoverComponent } from './explorer-filter-popover/explorer-filter-popover.component';
import { ExplorerMediaViewComponent } from './explorer-media-view/explorer-media-view.component';
import { ExplorerMediaDrawerComponent } from './explorer-media-drawer/explorer-media-drawer.component';
import { formatBytes, resolveBillingErrorMessage } from '../../utils/billing-format.utils';

@Component({
  selector: 'app-storage-explorer',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    ConfirmDialogComponent,
    ExplorerFolderTreeComponent,
    ExplorerFilterPopoverComponent,
    ExplorerMediaViewComponent,
    ExplorerMediaDrawerComponent,
  ],
  templateUrl: './storage-explorer.component.html',
})
export class StorageExplorerComponent implements OnInit {
  private readonly api = inject(BillingApiService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly searchInput$ = new Subject<string>();
  private overviewGen = 0;
  private requestGen = 0;

  readonly dateRange = input<DateRangeSelection | null>(null);
  readonly pendingConfirmAction = signal<{ kind: 'restore' | 'permanent_delete'; mediaId: string } | null>(null);

  readonly isLoading = signal<boolean>(true);
  readonly isLoadingMore = signal<boolean>(false);
  readonly errorMessage = signal<string | null>(null);
  readonly overview = signal<StorageExplorerOverviewResponse | null>(null);
  readonly selectedFolder = signal<SelectedFolder>({ type: 'DELETED_MEDIA', name: 'Deleted Media' });
  readonly items = signal<ExplorerMediaItemDTO[]>([]);
  readonly totalItems = signal<number>(0);
  readonly currentPage = signal<number>(0);
  readonly pageSize = signal<number>(20);
  readonly hasMore = signal<boolean>(false);
  readonly searchQuery = signal<string>('');
  readonly viewMode = signal<'LIST' | 'GRID'>('LIST');
  readonly selectedTag = signal<string>('ALL');
  readonly selectedMediaDetail = signal<ExplorerMediaItemDTO | null>(null);
  readonly actionFeedback = signal<{ type: 'success' | 'error'; message: string } | null>(null);

  readonly formatBytes = formatBytes;

  constructor() {
    effect(() => {
      this.dateRange();
      untracked(() => {
        this.retryLoad();
      });
    });
  }

  ngOnInit(): void {
    this.searchInput$
      .pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.loadFolderItems(0, false));
  }

  retryLoad(): void {
    this.errorMessage.set(null);
    this.loadOverview();
    this.loadFolderItems(0, false);
  }

  loadOverview(): void {
    const gen = ++this.overviewGen;
    const range = this.dateRange();
    this.api.getExplorerOverview(range?.startDate, range?.endDate)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => {
          if (gen !== this.overviewGen) return;
          this.overview.set(res);
        },
        error: (err) => {
          if (gen !== this.overviewGen) return;
          this.errorMessage.set(resolveBillingErrorMessage(err, 'Unable to load storage explorer overview right now.'));
        }
      });
  }

  loadMoreItems(): void {
    if (!this.hasMore() || this.isLoading() || this.isLoadingMore()) return;
    this.loadFolderItems(this.currentPage() + 1, true);
  }

  loadFolderItems(page = 0, append = false): void {
    const gen = append ? this.requestGen : ++this.requestGen;
    if (append) {
      this.isLoadingMore.set(true);
    } else {
      this.errorMessage.set(null);
      this.isLoading.set(true);
      this.isLoadingMore.set(false);
      this.currentPage.set(0);
      this.items.set([]);
    }
    const folder = this.selectedFolder();
    const range = this.dateRange();

    this.api.getExplorerItems({
      folderType: folder.type,
      folderRefId: folder.refId,
      startDate: range?.startDate,
      endDate: range?.endDate,
      page,
      size: this.pageSize(),
      search: this.searchQuery(),
      tag: this.selectedTag() !== 'ALL' ? this.selectedTag() : undefined,
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (res) => {
        if (gen !== this.requestGen) return;
        const normalized = normalizeSpringPage(res, page, this.pageSize());
        if (append) {
          this.items.update(prev => appendUniqueByKey(prev, normalized.items, i => i.id));
        } else {
          this.items.set(normalized.items);
        }
        this.currentPage.set(normalized.pageNumber);
        this.totalItems.set(normalized.totalElements);
        this.hasMore.set(normalized.hasMore);
        this.isLoading.set(false);
        this.isLoadingMore.set(false);
      },
      error: (err) => {
        if (gen !== this.requestGen) return;
        if (!append) {
          this.errorMessage.set(resolveBillingErrorMessage(err, 'Unable to load storage explorer items right now.'));
        }
        this.isLoading.set(false);
        this.isLoadingMore.set(false);
      }
    });
  }

  onFolderSelected(folder: SelectedFolder): void {
    this.selectedFolder.set(folder);
    if (folder.type === 'GALLERY' || folder.type === 'PROFILE_PICTURES') {
      this.selectedTag.set('ALL');
    }
    this.loadFolderItems(0, false);
  }

  onTagFilterChange(tag: string): void {
    this.selectedTag.set(tag);
    this.loadFolderItems(0, false);
  }

  onSearchInput(value: string): void {
    this.searchQuery.set(value);
    this.searchInput$.next(value.trim());
  }

  private isActionAllowed(mediaId: string, kind: 'restore' | 'permanent_delete'): boolean {
    const target = this.items().find((item) => item.id === mediaId) ?? this.selectedMediaDetail();
    if (!target || target.permanentlyDeleted) {
      return false;
    }
    return kind === 'restore'
      ? target.canRestore
      : (target.canPermanentlyDelete ?? target.canRestore);
  }

  restoreItem(payload: { mediaId: string; event: Event }): void {
    payload.event.stopPropagation();
    if (!this.isActionAllowed(payload.mediaId, 'restore')) {
      this.actionFeedback.set({
        type: 'error',
        message: 'Restore unavailable: deleted media can only be restored before 11:55 PM IST on the day of deletion.',
      });
      return;
    }
    this.pendingConfirmAction.set({ kind: 'restore', mediaId: payload.mediaId });
  }

  permanentDeleteItem(payload: { mediaId: string; event: Event }): void {
    payload.event.stopPropagation();
    if (!this.isActionAllowed(payload.mediaId, 'permanent_delete')) {
      this.actionFeedback.set({
        type: 'error',
        message: 'Permanent delete unavailable: deleted media can only be permanently deleted before 11:55 PM IST on the day of deletion.',
      });
      return;
    }
    this.pendingConfirmAction.set({ kind: 'permanent_delete', mediaId: payload.mediaId });
  }

  onConfirmDialogAccepted(): void {
    const action = this.pendingConfirmAction();
    this.pendingConfirmAction.set(null);
    if (!action) return;

    this.actionFeedback.set(null);
    if (action.kind === 'restore') {
      this.api.restoreMedia(action.mediaId)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: () => {
            this.actionFeedback.set({ type: 'success', message: 'Media restored back to its original location.' });
            this.loadOverview();
            this.loadFolderItems(0, false);
            if (this.selectedMediaDetail()?.id === action.mediaId) {
              this.selectedMediaDetail.set(null);
            }
          },
          error: (err) => {
            const msg = err?.error?.detail || err?.error?.message || 'Failed to restore media item.';
            this.actionFeedback.set({ type: 'error', message: msg });
            this.loadFolderItems(0, false);
          }
        });
      return;
    }

    this.api.permanentlyDeleteMedia(action.mediaId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.actionFeedback.set({ type: 'success', message: 'Media permanently deleted.' });
          this.loadOverview();
          this.loadFolderItems(0, false);
          if (this.selectedMediaDetail()?.id === action.mediaId) {
            this.selectedMediaDetail.set(null);
          }
        },
        error: (err) => {
          const msg = err?.error?.detail || err?.error?.message || 'Failed to permanently delete media item.';
          this.actionFeedback.set({ type: 'error', message: msg });
          this.loadFolderItems(0, false);
        }
      });
  }

  onConfirmDialogCancelled(): void {
    this.pendingConfirmAction.set(null);
  }
}
