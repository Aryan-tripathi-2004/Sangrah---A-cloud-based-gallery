import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OnDestroy,
  PLATFORM_ID,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { EventApiService } from '../../core/api/services/event-api.service';
import { GalleryApiService } from '../../core/api/services/gallery-api.service';
import { Event, MediaItem } from '../../core/api/models/api.models';
import { extractErrorMessage } from '../../core/errors/api-error.model';
import { UiToastService } from './toast.service';
import { installDialogClosedByFallback } from '../../features/billing/utils/billing-format.utils';

@Component({
  selector: 'app-share-modal',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, FormsModule],
  templateUrl: './share-modal.component.html',
})
export class ShareModalComponent implements OnDestroy {
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly eventApi = inject(EventApiService);
  private readonly galleryApi = inject(GalleryApiService);
  private readonly toast = inject(UiToastService);
  private cleanupFallback: (() => void) | null = null;

  readonly open = input<boolean>(false);
  readonly mode = input<'event' | 'gallery-media'>('event');
  readonly eventShareUrl = input<string>('');
  readonly mediaItem = input<MediaItem | null>(null);

  readonly closed = output<void>();
  readonly requestQr = output<void>();
  readonly sharedToEvent = output<string>();

  readonly dialogEl = viewChild<ElementRef<HTMLDialogElement>>('dialogEl');
  readonly eligibleEvents = signal<Event[]>([]);
  readonly selectedEventId = signal<string>('');
  readonly eventsLoading = signal<boolean>(false);
  readonly sharingExternal = signal<boolean>(false);
  readonly sharingToEvent = signal<boolean>(false);

  constructor() {
    effect(() => {
      if (!this.isBrowser) return;
      const shouldOpen = this.open();
      const modeVal = this.mode();
      if (shouldOpen && modeVal === 'gallery-media') {
        this.loadEvents();
      }
      queueMicrotask(() => {
        const dialog = this.dialogEl()?.nativeElement;
        if (!dialog) return;
        if (!this.cleanupFallback) {
          this.cleanupFallback = installDialogClosedByFallback(dialog);
        }
        if (shouldOpen && !dialog.open) {
          dialog.showModal();
        } else if (!shouldOpen && dialog.open) {
          dialog.close();
        }
      });
    });
  }

  private loadEvents(): void {
    this.eventsLoading.set(true);
    this.eventApi.getMyEvents(0, 50).subscribe({
      next: (res) => {
        const list = Array.isArray(res) ? res : (res?.content || []);
        this.eligibleEvents.set(list);
        if (list.length > 0 && !this.selectedEventId()) {
          const firstId = list[0].id || list[0].eventId || '';
          if (firstId) {
            this.selectedEventId.set(firstId);
          }
        }
        this.eventsLoading.set(false);
      },
      error: () => {
        this.eligibleEvents.set([]);
        this.eventsLoading.set(false);
      },
    });
  }

  closeDialog(): void {
    this.dialogEl()?.nativeElement.close('dismiss');
  }

  onDialogClose(): void {
    const dialog = this.dialogEl()?.nativeElement;
    if (dialog) dialog.returnValue = '';
    this.closed.emit();
  }

  async copyEventUrl(): Promise<void> {
    if (!this.isBrowser) return;
    try {
      await navigator.clipboard.writeText(this.eventShareUrl());
      this.toast.success('Event link copied');
    } catch {
      this.toast.error('Failed to copy link');
    }
  }

  async shareViaNativeWebShare(): Promise<void> {
    const item = this.mediaItem();
    if (!this.isBrowser || !item) return;
    if (typeof navigator.share !== 'function') {
      this.toast.info('Native app sharing requires a supported browser (mobile Safari/Chrome/Edge). Download the file to share manually.');
      return;
    }

    this.sharingExternal.set(true);
    try {
      const response = await fetch(this.galleryApi.getGalleryMediaFile(item.id));
      const blob = await response.blob();
      const file = new File([blob], item.originalFileName || 'sangrah-media', {
        type: item.mimeType || blob.type || 'application/octet-stream',
      });
      if (typeof navigator.canShare === 'function' && !navigator.canShare({ files: [file] })) {
        this.toast.info('This device does not support direct file sharing. Downloading instead.');
        this.triggerFallbackDownload(blob, item.originalFileName);
      } else {
        await navigator.share({ title: item.originalFileName, files: [file] });
      }
    } catch (err) {
      if ((err as Error)?.name !== 'AbortError') {
        this.toast.error(extractErrorMessage(err, 'Unable to share file'));
      }
    } finally {
      this.sharingExternal.set(false);
    }
  }

  shareToSelectedEvent(): void {
    const item = this.mediaItem();
    const eventId = this.selectedEventId();
    if (!item || !eventId) return;
    this.sharingToEvent.set(true);
    this.galleryApi.shareToEvent(item.id, eventId).subscribe({
      next: (res) => {
        this.sharingToEvent.set(false);
        this.toast.success(res.message || 'Shared to event');
        this.sharedToEvent.emit(eventId);
        this.closeDialog();
      },
      error: (err) => {
        this.sharingToEvent.set(false);
        this.toast.error(extractErrorMessage(err, 'Failed sharing media to event'));
      },
    });
  }

  private triggerFallbackDownload(blob: Blob, filename: string): void {
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename || 'sangrah-media';
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  ngOnDestroy(): void {
    this.cleanupFallback?.();
  }
}
