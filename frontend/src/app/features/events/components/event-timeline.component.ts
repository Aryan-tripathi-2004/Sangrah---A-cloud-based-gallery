import { Component, OnInit, inject, ChangeDetectionStrategy, signal, computed, DestroyRef, input } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { EventService, EventMediaStatus } from '../event.service';
import { EventApiService } from '../../../core/api/services/event-api.service';
import { MediaItem } from '../../../core/api/models/api.models';
import { MediaPreviewModalComponent } from '../../gallery/components/media-preview-modal.component';

@Component({
  selector: 'app-event-timeline',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [MediaPreviewModalComponent],
  templateUrl: './event-timeline.component.html',
})
export class EventTimelineComponent implements OnInit {
  readonly eventId = input.required<string>();

  private readonly eventService = inject(EventService);
  private readonly api = inject(EventApiService);
  private readonly destroyRef = inject(DestroyRef);

  readonly sortBy = signal<'newest' | 'oldest'>('newest');
  readonly tokenReady = signal(true);
  readonly failedImageIds = signal<Set<string>>(new Set());

  // Preview modal state
  readonly previewOpen = signal(false);
  readonly previewMedia = signal<MediaItem | null>(null);
  readonly previewFileUrl = signal<string | null>(null);

  // Computed media states aligning with template bindings
  readonly approvedMedia = computed(() =>
    this.eventService.eventMedia().filter((m) => m.status === 'APPROVED')
  );

  readonly sortedMedia = computed(() => {
    return [...this.approvedMedia()].sort((a, b) => {
      const ta = new Date(a.uploadedAt).getTime();
      const tb = new Date(b.uploadedAt).getTime();
      return this.sortBy() === 'newest' ? tb - ta : ta - tb;
    });
  });

  readonly approvedCount = this.eventService.approvedCount;
  readonly pendingCount = this.eventService.pendingCount;
  readonly rejectedCount = this.eventService.rejectedCount;
  readonly hasMore = this.eventService.hasMoreEventMedia;
  readonly isLoading = this.eventService.loading;

  loadMore(): void {
    if (!this.isLoading() && this.hasMore()) {
      this.eventService.loadMoreEventMedia(this.eventId(), 'timeline')
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          error: (error) => console.error('Failed to load more media:', error),
        });
    }
  }

  ngOnInit(): void {
    const id = this.eventId();
    if (id && (this.eventService.eventMedia().length === 0 || this.eventService.currentMediaView() !== 'timeline')) {
      this.eventService.loadEventMedia(id, 0, 50, false, 'timeline')
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          error: (error) => console.error('Failed to load media:', error),
        });
    }
  }

  toggleSort(): void {
    this.sortBy.update((v) => (v === 'newest' ? 'oldest' : 'newest'));
  }

  isVideo(item: EventMediaStatus): boolean {
    if (item.mediaType === 'VIDEO') return true;
    const mime = (item.mimeType || '').toLowerCase();
    if (mime.startsWith('video/')) return true;
    const name = (item.fileName || '').toLowerCase();
    return /\.(mp4|webm|mov|ogg|m4v|mkv)$/i.test(name);
  }

  getMediaUrl(mediaId: string): string {
    return this.api.getEventMediaFile(this.eventId(), mediaId);
  }

  onImageError(event: Event, media?: EventMediaStatus): void {
    if (media) {
      this.failedImageIds.update((set) => {
        const next = new Set(set);
        next.add(media.mediaId);
        return next;
      });
    }
  }

  onMediaError(event: Event): void {
    const el = event.target as HTMLVideoElement;
    console.warn('Failed to load video media:', el?.currentSrc || el?.src);
  }

  onTileClick(event: MouseEvent, media: EventMediaStatus): void {
    const target = event.target as HTMLElement | null;
    if (!target) return;

    if (target.closest('video') || target.closest('button') || target.closest('a') || (target.tagName === 'BUTTON')) {
      return;
    }

    const item: MediaItem = {
      id: media.mediaId,
      originalFileName: media.fileName || media.mediaId,
      mimeType: media.mimeType || 'application/octet-stream',
      sizeBytes: 0,
      type: this.isVideo(media) ? 'VIDEO' : 'IMAGE',
      checksumSha256: '',
      metadata: {},
      uploadedAt: media.uploadedAt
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

  deleteMedia(event: MouseEvent, mediaId: string): void {
    event.stopPropagation();

    // 1. Instant optimistic UI deletion (0ms latency)
    this.eventService.eventMedia.update((list) => list.filter((m) => m.mediaId !== mediaId));
    if (this.eventService.serverApprovedCount() !== null) {
      this.eventService.serverApprovedCount.update((c) => Math.max(0, (c ?? 1) - 1));
    }
    this.closePreview();

    // 2. Trigger asynchronous server deletion in background
    const id = this.eventId();
    this.api.deleteEventMedia(id, mediaId).pipe(
      takeUntilDestroyed(this.destroyRef)
    ).subscribe({
      error: (err) => {
        console.error('Failed to delete media on server:', err);
        // Only on error, reload state from backend to restore accurate state
        this.eventService.loadEventMedia(id, 0, 50, false, 'timeline').subscribe();
      }
    });
  }

  onDeleteFromPreview(mediaId: string): void {
    // 1. Instant optimistic UI deletion (0ms latency)
    this.eventService.eventMedia.update((list) => list.filter((m) => m.mediaId !== mediaId));
    if (this.eventService.serverApprovedCount() !== null) {
      this.eventService.serverApprovedCount.update((c) => Math.max(0, (c ?? 1) - 1));
    }
    this.closePreview();

    // 2. Trigger asynchronous server deletion in background
    const id = this.eventId();
    this.api.deleteEventMedia(id, mediaId).pipe(
      takeUntilDestroyed(this.destroyRef)
    ).subscribe({
      error: (err) => {
        console.error('Failed to delete media from preview on server:', err);
        this.eventService.loadEventMedia(id, 0, 50, false, 'timeline').subscribe();
      }
    });
  }
}