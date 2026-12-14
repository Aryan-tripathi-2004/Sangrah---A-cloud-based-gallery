import { Component, inject, ChangeDetectionStrategy, DestroyRef, signal, input, output, computed } from '@angular/core';
import { CommonModule } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { GalleryApiService } from '../../../core/api/services/gallery-api.service';
import { MediaItem } from '../../../core/api/models/api.models';
import { extractErrorMessage } from '../../../core/errors/api-error.model';
import { isWithinSameDayIstTrashWindow } from '../../../core/errors/purge-window.util';
import { MasonryMediaCardComponent } from '../../../shared/components/masonry-media-card/masonry-media-card.component';
import { MediaDownloadService } from '../../../shared/services/media-download.service';
import { UiToastService } from '../../../shared/ui/toast.service';
import { formatBytes } from '../../billing/utils/billing-format.utils';

@Component({
  selector: 'app-media-item',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block break-inside-avoid' },
  imports: [CommonModule, MasonryMediaCardComponent],
  templateUrl: './media-item.component.html',
})
export class MediaItemComponent {
  private readonly api = inject(GalleryApiService);
  private readonly downloadService = inject(MediaDownloadService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly mediaInput = input.required<MediaItem>({ alias: 'media' });
  readonly selectable = input<boolean>(false);
  readonly selected = input<boolean>(false);
  readonly trashed = input<boolean>(false);

  readonly preview = output<MediaItem>();
  readonly delete = output<string>();
  readonly restore = output<string>();
  readonly permanentDelete = output<string>();
  readonly toggleFavorite = output<MediaItem>();
  readonly selectionToggled = output<string>();

  readonly imageLoaded = signal<boolean>(false);
  readonly hasError = signal<boolean>(false);
  readonly canModifyTrashed = computed(() =>
    isWithinSameDayIstTrashWindow(this.mediaInput().deletedAt, this.mediaInput().permanentlyDeletedAt)
  );
  readonly fileUrl = computed(() => this.api.getGalleryMediaFile(this.mediaInput().id));
  readonly isVideo = computed(() => {
    const item = this.mediaInput();
    if ((item.type || '').toUpperCase() === 'VIDEO') return true;
    const mime = (item.mimeType || '').toLowerCase();
    if (mime.startsWith('video/')) return true;
    return /\.(mp4|webm|mov|ogg|m4v|mkv|avi)$/i.test(item.originalFileName || '');
  });
  readonly isImage = computed(() => !this.isVideo());

  get media(): MediaItem {
    return this.mediaInput();
  }

  onCardClick(): void {
    if (this.selectable()) {
      this.selectionToggled.emit(this.mediaInput().id);
      return;
    }
    this.preview.emit(this.mediaInput());
  }

  onImageError(): void {
    this.hasError.set(true);
    this.imageLoaded.set(false);
  }

  onImageLoad(): void {
    this.hasError.set(false);
    this.imageLoaded.set(true);
  }

  onDownload(event: MouseEvent): void {
    event.stopPropagation();
    const item = this.mediaInput();
    this.downloadService
      .downloadFile(this.api.getGalleryMediaDownloadUrl(item.id), item.originalFileName)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        error: (err) => this.toast.error(extractErrorMessage(err, 'Failed to download media.')),
      });
  }

  formatSize(bytes: number): string {
    return formatBytes(bytes);
  }
}
