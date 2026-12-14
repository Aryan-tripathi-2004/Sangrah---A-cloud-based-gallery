import {
  Component,
  DestroyRef,
  inject,
  ChangeDetectionStrategy,
  HostListener,
  input,
  output,
  computed,
  signal,
  effect,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { GalleryApiService } from '../../../core/api/services/gallery-api.service';
import { MediaItem } from '../../../core/api/models/api.models';
import { extractErrorMessage } from '../../../core/errors/api-error.model';
import { isWithinSameDayIstTrashWindow } from '../../../core/errors/purge-window.util';
import { MediaDownloadService } from '../../../shared/services/media-download.service';
import { UiToastService } from '../../../shared/ui/toast.service';
import { formatBytes } from '../../billing/utils/billing-format.utils';

@Component({
  selector: 'app-media-preview-modal',
  standalone: true,
  imports: [CommonModule, FormsModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './media-preview-modal.component.html',
  styles: [
    `
      :host { display: block; }
      img, video { -webkit-user-select: none; user-select: none; }
    `,
  ],
})
export class MediaPreviewModalComponent {
  private readonly api = inject(GalleryApiService);
  private readonly downloadService = inject(MediaDownloadService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly isOpenInput = input<boolean>(false, { alias: 'isOpen' });
  readonly mediaInput = input<MediaItem | null>(null, { alias: 'media' });
  readonly fileUrlOverride = input<string | null | undefined>(null);
  readonly readOnly = input<boolean>(false);

  readonly closeModal = output<void>();
  readonly mediaUpdated = output<MediaItem>();
  readonly deleteRequested = output<MediaItem>();
  readonly restoreRequested = output<MediaItem>();
  readonly permanentDeleteRequested = output<MediaItem>();
  readonly shareRequested = output<MediaItem>();

  readonly descriptionDraft = signal<string>('');
  readonly tagInput = signal<string>('');
  readonly tagsDraft = signal<string[]>([]);
  readonly isFavoriteDraft = signal<boolean>(false);
  readonly saving = signal<boolean>(false);
  readonly mediaLoadError = signal<boolean>(false);

  readonly canModifyTrashed = computed(() => {
    const m = this.mediaInput();
    return Boolean(m?.deletedAt) && isWithinSameDayIstTrashWindow(m?.deletedAt, m?.permanentlyDeletedAt);
  });

  readonly fileUrlComputed = computed(() => {
    if (!this.isOpenInput()) return '';
    const override = this.fileUrlOverride();
    if (override && override.length > 0) return override;
    const m = this.mediaInput();
    return m ? this.api.getGalleryMediaFile(m.id) : '';
  });

  readonly isVideoMedia = computed(() => {
    const m = this.mediaInput();
    if (!m) return false;
    if ((m.type || '').toUpperCase() === 'VIDEO') return true;
    const mime = (m.mimeType || '').toLowerCase();
    if (mime.startsWith('video/')) return true;
    return /\.(mp4|webm|mov|ogg|m4v|mkv|avi)$/i.test(m.originalFileName || '');
  });

  constructor() {
    effect(() => {
      const m = this.mediaInput();
      if (m) {
        this.descriptionDraft.set(m.description || '');
        this.tagsDraft.set(m.tags ? [...m.tags] : []);
        this.isFavoriteDraft.set(Boolean(m.isFavorite));
        this.mediaLoadError.set(false);
        this.tagInput.set('');
      }
    });
  }

  get isOpen(): boolean {
    return this.isOpenInput();
  }

  get media(): MediaItem | null {
    return this.mediaInput();
  }

  get fileUrl(): string {
    return this.fileUrlComputed();
  }

  @HostListener('document:keydown.escape', ['$event'])
  onEscapeKey(event: Event): void {
    if (this.isOpenInput()) {
      event.preventDefault();
      this.close();
    }
  }

  close(): void {
    this.closeModal.emit();
  }

  onMediaError(): void {
    this.mediaLoadError.set(true);
  }

  toggleFavorite(): void {
    const m = this.mediaInput();
    if (!m || this.readOnly()) return;
    const nextVal = !this.isFavoriteDraft();
    this.isFavoriteDraft.set(nextVal);
    this.api.updateGalleryMedia(m.id, { isFavorite: nextVal }).subscribe({
      next: (updated) => {
        this.mediaUpdated.emit(updated);
        this.toast.success(nextVal ? 'Added to favorites' : 'Removed from favorites');
      },
      error: (err) => {
        this.isFavoriteDraft.set(!nextVal);
        this.toast.error(extractErrorMessage(err, 'Failed to update favorite'));
      },
    });
  }

  addTag(): void {
    const raw = this.tagInput().trim();
    if (!raw) return;
    const current = this.tagsDraft();
    if (!current.includes(raw) && current.length < 20) {
      this.tagsDraft.set([...current, raw]);
    }
    this.tagInput.set('');
  }

  removeTag(tag: string): void {
    this.tagsDraft.set(this.tagsDraft().filter((t) => t !== tag));
  }

  saveMetadata(): void {
    const m = this.mediaInput();
    if (!m || this.readOnly()) return;
    this.saving.set(true);
    this.api.updateGalleryMedia(m.id, {
      description: this.descriptionDraft(),
      tags: this.tagsDraft(),
    }).subscribe({
      next: (updated) => {
        this.saving.set(false);
        this.mediaUpdated.emit(updated);
        this.toast.success('Media details updated');
      },
      error: (err) => {
        this.saving.set(false);
        this.toast.error(extractErrorMessage(err, 'Failed to save details'));
      },
    });
  }

  downloadMedia(): void {
    const m = this.mediaInput();
    if (!m) return;
    const override = this.fileUrlOverride();
    const downloadUrl = override && override.length > 0
      ? override
      : this.api.getGalleryMediaDownloadUrl(m.id);

    this.downloadService
      .downloadFile(downloadUrl, m.originalFileName)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        error: (err) => this.toast.error(extractErrorMessage(err, 'Failed to download media.')),
      });
  }

  formatSize(bytes: number): string {
    return formatBytes(bytes);
  }
}
