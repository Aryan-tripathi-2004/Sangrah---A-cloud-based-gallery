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
import { map } from 'rxjs/operators';
import { MediaItem } from '../../../core/api/models/api.models';
import { EventApiService } from '../../../core/api/services/event-api.service';
import { extractErrorMessage } from '../../../core/errors/api-error.model';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog/confirm-dialog.component';
import { HoverVideoPreviewDirective } from '../../../shared/directives/hover-video-preview.directive';
import { UserAvatarComponent } from '../../../shared/components/user-avatar/user-avatar.component';
import { UiToastService } from '../../../shared/ui/toast.service';
import { MediaPreviewModalComponent } from '../../gallery/components/media-preview-modal.component';
import { EventService } from '../event.service';

export interface MediaApprovalItem {
  mediaId: string;
  uploaderId?: string;
  uploaderName?: string;
  uploaderAvatarUrl?: string;
  fileName?: string;
  mimeType?: string;
  sizeBytes?: number;
  uploadedAt?: string;
  status?: string;
  reason?: string;
}

export interface UploaderGroup {
  uploaderId: string;
  uploaderName?: string;
  uploaderAvatarUrl?: string;
  pendingCount: number;
  approvedCount: number;
  rejectedCount: number;
  mediaList: MediaApprovalItem[];
}

@Component({
  selector: 'app-event-media-approval',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, FormsModule, HoverVideoPreviewDirective, MediaPreviewModalComponent, UserAvatarComponent, ConfirmDialogComponent],
  templateUrl: './event-media-approval.component.html',
})
export class EventMediaApprovalComponent implements OnInit {
  readonly eventId = input.required<string>();
  readonly isOwner = input<boolean>(false);
  readonly mediaUpdated = output<void>();

  private readonly eventService = inject(EventService);
  private readonly api = inject(EventApiService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly filterStatus = signal<'all' | 'PENDING' | 'APPROVED' | 'REJECTED'>('PENDING');
  readonly mediaFilterStatus = signal<'all' | 'PENDING' | 'APPROVED' | 'REJECTED'>('PENDING');
  readonly selectedUploaderId = signal<string | null>(null);
  readonly selectedMediaIds = signal<Set<string>>(new Set());

  readonly rejectTargetIds = signal<string[] | null>(null);
  readonly rejectionReason = signal<string>('');
  readonly processingId = signal<string | null>(null);
  readonly bulkProcessing = signal<boolean>(false);

  readonly previewOpen = signal<boolean>(false);
  readonly previewMedia = signal<MediaItem | null>(null);
  readonly previewFileUrl = signal<string | null>(null);
  readonly failedMediaIds = signal<Set<string>>(new Set());
  readonly pendingDeleteId = signal<string | null>(null);

  readonly uploaderGroups = computed<UploaderGroup[]>(() => {
    const items = this.eventService.eventMedia();
    const grouped = new Map<string, UploaderGroup>();

    for (const media of items) {
      const uploaderId = media.uploaderId || 'unknown';
      if (!grouped.has(uploaderId)) {
        grouped.set(uploaderId, {
          uploaderId,
          uploaderName: media.uploaderName,
          uploaderAvatarUrl: media.uploaderAvatarUrl,
          pendingCount: 0,
          approvedCount: 0,
          rejectedCount: 0,
          mediaList: [],
        });
      }
      const group = grouped.get(uploaderId)!;
      group.mediaList.push({
        mediaId: media.mediaId,
        uploaderId: media.uploaderId,
        uploaderName: media.uploaderName,
        uploaderAvatarUrl: media.uploaderAvatarUrl,
        fileName: media.fileName,
        mimeType: media.mimeType,
        sizeBytes: media.sizeBytes,
        uploadedAt: media.uploadedAt,
        status: media.status,
        reason: media.reason,
      });

      if (media.status === 'PENDING') group.pendingCount++;
      else if (media.status === 'APPROVED') group.approvedCount++;
      else if (media.status === 'REJECTED') group.rejectedCount++;
    }
    return Array.from(grouped.values());
  });

  readonly filteredUploaders = computed<UploaderGroup[]>(() => {
    const groups = this.uploaderGroups();
    const status = this.filterStatus();
    if (status === 'PENDING') return groups.filter((g) => g.pendingCount > 0);
    if (status === 'APPROVED') return groups.filter((g) => g.approvedCount > 0 && g.pendingCount === 0);
    if (status === 'REJECTED') return groups.filter((g) => g.rejectedCount > 0);
    return groups;
  });

  readonly selectedUploader = computed<UploaderGroup | null>(() => {
    const id = this.selectedUploaderId();
    if (!id) return null;
    return this.uploaderGroups().find((g) => g.uploaderId === id) || null;
  });

  readonly filteredMediaFromUploader = computed<MediaApprovalItem[]>(() => {
    const selected = this.selectedUploader();
    if (!selected) return [];
    const filter = this.mediaFilterStatus();
    if (filter === 'all') return selected.mediaList;
    return selected.mediaList.filter((m) => m.status === filter);
  });

  readonly pendingCount = this.eventService.pendingCount;
  readonly hasMore = this.eventService.hasMoreEventMedia;
  readonly isLoading = this.eventService.loading;

  ngOnInit(): void {
    const id = this.eventId();
    if (id && (this.eventService.eventMedia().length === 0 || this.eventService.currentMediaView() !== undefined)) {
      this.eventService
        .loadEventMedia(id)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          error: (err) => this.toast.error(extractErrorMessage(err, 'Failed to load event uploads.')),
        });
    }
  }

  selectUploader(group: UploaderGroup | null): void {
    this.selectedUploaderId.set(group ? group.uploaderId : null);
    this.selectedMediaIds.set(new Set());
  }

  loadMore(): void {
    if (!this.isLoading() && this.hasMore()) {
      this.eventService
        .loadMoreEventMedia(this.eventId())
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe();
    }
  }

  getUploaderDisplayName(group: UploaderGroup | null): string {
    if (!group) return 'Uploader';
    return group.uploaderName?.trim() ? group.uploaderName : 'Guest Contributor';
  }

  isVideo(mimeType?: string, fileName?: string): boolean {
    if ((mimeType || '').toLowerCase().startsWith('video/')) return true;
    return /\.(mp4|webm|mov|ogg|m4v|mkv)$/i.test(fileName || '');
  }

  getMediaUrl(mediaId: string): string {
    return this.api.getEventMediaFileUrl(this.eventId(), mediaId);
  }

  onMediaLoadError(mediaId: string): void {
    this.failedMediaIds.update((s) => {
      const next = new Set(s);
      next.add(mediaId);
      return next;
    });
  }

  isSelected(mediaId: string): boolean {
    return this.selectedMediaIds().has(mediaId);
  }

  selectedCount(): number {
    return this.selectedMediaIds().size;
  }

  selectedIdArray(): string[] {
    return Array.from(this.selectedMediaIds());
  }

  toggleSelection(mediaId: string): void {
    this.selectedMediaIds.update((prev) => {
      const next = new Set(prev);
      if (next.has(mediaId)) next.delete(mediaId);
      else next.add(mediaId);
      return next;
    });
  }

  toggleSelectAllPending(): void {
    const visible = this.filteredMediaFromUploader().filter((m) => m.status === 'PENDING');
    const current = this.selectedMediaIds();
    const allSelected = visible.length > 0 && visible.every((m) => current.has(m.mediaId));
    if (allSelected) {
      this.selectedMediaIds.set(new Set());
    } else {
      this.selectedMediaIds.set(new Set(visible.map((m) => m.mediaId)));
    }
  }

  openPreview(media: MediaApprovalItem): void {
    const item: MediaItem = {
      id: media.mediaId,
      originalFileName: media.fileName || media.mediaId,
      mimeType: media.mimeType || 'application/octet-stream',
      sizeBytes: media.sizeBytes ?? 0,
      type: this.isVideo(media.mimeType, media.fileName) ? 'VIDEO' : 'IMAGE',
      checksumSha256: '',
      metadata: {},
      uploadedAt: media.uploadedAt || new Date().toISOString(),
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

  onApprove(mediaId: string): void {
    this.processingId.set(mediaId);
    this.eventService
      .updateEventMediaStatus(this.eventId(), mediaId, 'APPROVED')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.processingId.set(null);
          this.toast.success('Media approved.');
          this.mediaUpdated.emit();
        },
        error: (err) => {
          this.processingId.set(null);
          this.toast.error(extractErrorMessage(err, 'Approval failed.'));
        },
      });
  }

  bulkApproveSelected(): void {
    const ids = this.selectedIdArray();
    if (ids.length === 0) return;
    this.bulkProcessing.set(true);
    this.api
      .bulkModerateMedia(this.eventId(), ids, 'APPROVED')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.bulkProcessing.set(false);
          this.selectedMediaIds.set(new Set());
          this.toast.success(`Approved ${ids.length} item(s).`);
          this.mediaUpdated.emit();
        },
        error: (err) => {
          this.bulkProcessing.set(false);
          this.toast.error(extractErrorMessage(err, 'Bulk approval failed.'));
        },
      });
  }

  openRejectModal(mediaIds: string[]): void {
    this.rejectTargetIds.set(mediaIds);
    this.rejectionReason.set('');
  }

  confirmRejectModal(): void {
    const ids = this.rejectTargetIds();
    if (!ids || ids.length === 0) return;
    const reason = this.rejectionReason().trim() || undefined;
    this.bulkProcessing.set(true);

    const req$ =
      ids.length === 1
        ? this.eventService.updateEventMediaStatus(this.eventId(), ids[0], 'REJECTED', reason).pipe(map(() => void 0))
        : this.api.bulkModerateMedia(this.eventId(), ids, 'REJECTED', reason).pipe(map(() => void 0));

    req$.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.bulkProcessing.set(false);
        this.rejectTargetIds.set(null);
        this.rejectionReason.set('');
        this.selectedMediaIds.set(new Set());
        this.toast.info(`Rejected ${ids.length} item(s).`);
        this.mediaUpdated.emit();
      },
      error: (err) => {
        this.bulkProcessing.set(false);
        this.toast.error(extractErrorMessage(err, 'Rejection failed.'));
      },
    });
  }

  promptDelete(mediaId: string): void {
    this.pendingDeleteId.set(mediaId);
  }

  confirmDelete(): void {
    const mediaId = this.pendingDeleteId();
    if (!mediaId) return;
    this.pendingDeleteId.set(null);
    this.processingId.set(mediaId);

    this.api
      .deleteEventMedia(this.eventId(), mediaId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.processingId.set(null);
          this.toast.success('Media deleted.');
          this.eventService.loadEventMedia(this.eventId()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe();
          this.mediaUpdated.emit();
        },
        error: (err) => {
          this.processingId.set(null);
          this.toast.error(extractErrorMessage(err, 'Failed to delete media.'));
        },
      });
  }
}
