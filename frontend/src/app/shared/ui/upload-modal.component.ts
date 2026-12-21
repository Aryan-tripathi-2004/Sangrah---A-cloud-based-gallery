import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OnDestroy,
  PLATFORM_ID,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import {
  ChunkedUploadService,
  QueuedUploadItem,
  UploadTarget,
} from '../../core/uploads/chunked-upload.service';
import {
  formatBytes,
  installDialogClosedByFallback,
  syncModalDialogState,
} from '../../features/billing/utils/billing-format.utils';

@Component({
  selector: 'app-upload-modal',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './upload-modal.component.html',
})
export class UploadModalComponent implements OnDestroy {
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly uploadService = inject(ChunkedUploadService);
  private cleanupFallback: (() => void) | null = null;
  private readonly abortControllers = new Map<string, AbortController>();
  private activeQueueRunning = false;

  readonly open = input<boolean>(false);
  readonly target = input<UploadTarget>({ kind: 'gallery' });
  readonly targetLabel = input<string>('Gallery');

  readonly closed = output<void>();
  readonly uploadsFinished = output<number>();

  readonly dialogEl = viewChild<ElementRef<HTMLDialogElement>>('dialogEl');
  readonly fileInputEl = viewChild<ElementRef<HTMLInputElement>>('fileInputEl');

  readonly items = signal<QueuedUploadItem[]>([]);
  readonly dragging = signal<boolean>(false);
  readonly showSucceededList = signal<boolean>(false);
  readonly showFailedList = signal<boolean>(true);

  readonly completedItems = computed(() => this.items().filter((i) => i.status === 'completed'));
  readonly failedItems = computed(() => this.items().filter((i) => i.status === 'failed'));
  readonly activeOrWaitingItems = computed(() =>
    this.items().filter((i) => i.status === 'waiting' || i.status === 'uploading')
  );

  readonly uiState = computed<'select' | 'uploading' | 'complete' | 'issues'>(() => {
    const all = this.items();
    if (all.length === 0) return 'select';
    if (this.activeOrWaitingItems().length > 0) return 'uploading';
    if (this.failedItems().length > 0) return 'issues';
    if (this.completedItems().length > 0) return 'complete';
    return 'select';
  });

  readonly overallPercent = computed(() => {
    const all = this.items();
    if (all.length === 0) return 0;
    const sum = all.reduce((acc, item) => acc + (item.status === 'completed' ? 100 : item.progressPercent), 0);
    return Math.round(sum / all.length);
  });

  readonly photoCount = computed(() => this.completedItems().filter((i) => i.type === 'IMAGE').length);
  readonly photoBytes = computed(() =>
    this.completedItems().filter((i) => i.type === 'IMAGE').reduce((s, i) => s + i.file.size, 0)
  );
  readonly videoCount = computed(() => this.completedItems().filter((i) => i.type === 'VIDEO').length);
  readonly videoBytes = computed(() =>
    this.completedItems().filter((i) => i.type === 'VIDEO').reduce((s, i) => s + i.file.size, 0)
  );
  readonly totalCompletedBytes = computed(() => this.photoBytes() + this.videoBytes());

  constructor() {
    effect(() => {
      if (!this.isBrowser) return;
      const shouldOpen = this.open();
      queueMicrotask(() => {
        const dialog = this.dialogEl()?.nativeElement;
        if (!dialog) return;
        if (!this.cleanupFallback) {
          this.cleanupFallback = installDialogClosedByFallback(dialog);
        }
        syncModalDialogState(dialog, shouldOpen);
      });
    });
  }

  formatSize(bytes: number): string {
    return formatBytes(bytes);
  }

  triggerBrowse(): void {
    this.fileInputEl()?.nativeElement.click();
  }

  onFilesPicked(event: Event): void {
    const inputEl = event.target as HTMLInputElement;
    if (inputEl?.files?.length) {
      this.enqueueFiles(Array.from(inputEl.files));
      inputEl.value = '';
    }
  }

  onDragOver(event: DragEvent): void {
    event.preventDefault();
    this.dragging.set(true);
  }

  onDragLeave(event: DragEvent): void {
    event.preventDefault();
    this.dragging.set(false);
  }

  onDrop(event: DragEvent): void {
    event.preventDefault();
    this.dragging.set(false);
    const files = event.dataTransfer?.files;
    if (files && files.length > 0) {
      this.enqueueFiles(Array.from(files));
    }
  }

  enqueueFiles(files: File[]): void {
    const additions: QueuedUploadItem[] = files.map((file, idx) => {
      const validationErr = this.uploadService.validateFile(file);
      return {
        id: `up_${Date.now()}_${idx}_${Math.random().toString(36).slice(2, 6)}`,
        file,
        status: validationErr ? 'failed' : 'waiting',
        progressPercent: 0,
        errorMessage: validationErr ?? undefined,
        type: this.uploadService.detectMediaCategory(file),
      };
    });

    this.items.update((prev) => [...prev, ...additions]);
    void this.processQueue();
  }

  private async processQueue(): Promise<void> {
    if (this.activeQueueRunning) return;
    this.activeQueueRunning = true;
    const currentTarget = this.target();
    let newlyCompleted = 0;

    try {
      const concurrency = 2;
      const runNext = async (): Promise<void> => {
        while (true) {
          const next = this.items().find((i) => i.status === 'waiting');
          if (!next) return;
          const controller = new AbortController();
          this.abortControllers.set(next.id, controller);
          this.patchItem(next.id, { status: 'uploading', progressPercent: 1 });

          try {
            await this.uploadService.uploadSingleFile(
              currentTarget,
              next.file,
              (pct) => this.patchItem(next.id, { progressPercent: pct }),
              controller.signal
            );
            this.patchItem(next.id, { status: 'completed', progressPercent: 100 });
            newlyCompleted++;
          } catch (err) {
            if (controller.signal.aborted) {
              this.patchItem(next.id, { status: 'cancelled' });
            } else {
              const message = err instanceof Error ? err.message : 'Upload failed.';
              this.patchItem(next.id, { status: 'failed', errorMessage: message });
            }
          } finally {
            this.abortControllers.delete(next.id);
          }
        }
      };

      await Promise.all([runNext(), runNext()]);
    } finally {
      this.activeQueueRunning = false;
      if (this.items().some((i) => i.status === 'waiting')) {
        void this.processQueue();
      } else if (newlyCompleted > 0) {
        this.uploadsFinished.emit(newlyCompleted);
      }
    }
  }

  private patchItem(id: string, patch: Partial<QueuedUploadItem>): void {
    this.items.update((list) => list.map((item) => (item.id === id ? { ...item, ...patch } : item)));
  }

  cancelItem(id: string): void {
    const controller = this.abortControllers.get(id);
    if (controller) {
      controller.abort();
      this.abortControllers.delete(id);
    }
    this.items.update((list) => list.filter((i) => i.id !== id));
  }

  removeFailed(): void {
    this.items.update((list) => list.filter((i) => i.status !== 'failed'));
  }

  retryAll(): void {
    this.items.update((list) =>
      list.map((i) => {
        if (i.status !== 'failed') return i;
        const validationErr = this.uploadService.validateFile(i.file);
        if (validationErr) {
          return { ...i, errorMessage: validationErr };
        }
        return { ...i, status: 'waiting', progressPercent: 0, errorMessage: undefined };
      })
    );
    void this.processQueue();
  }

  resetToSelect(): void {
    this.items.set([]);
  }

  closeDialog(): void {
    for (const c of this.abortControllers.values()) {
      c.abort();
    }
    this.abortControllers.clear();
    this.dialogEl()?.nativeElement.close('dismiss');
  }

  onDialogClose(): void {
    const dialog = this.dialogEl()?.nativeElement;
    if (dialog) dialog.returnValue = '';
    const hadCompleted = this.completedItems().length;
    this.items.set([]);
    if (hadCompleted > 0) {
      this.uploadsFinished.emit(hadCompleted);
    }
    this.closed.emit();
  }

  ngOnDestroy(): void {
    for (const c of this.abortControllers.values()) c.abort();
    this.cleanupFallback?.();
  }
}
