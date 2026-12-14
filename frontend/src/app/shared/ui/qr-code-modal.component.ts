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
  viewChild,
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { generateQrMatrix } from './qr-code.util';
import { UiToastService } from './toast.service';
import { installDialogClosedByFallback } from '../../features/billing/utils/billing-format.utils';

@Component({
  selector: 'app-qr-code-modal',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './qr-code-modal.component.html',
})
export class QrCodeModalComponent implements OnDestroy {
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly toast = inject(UiToastService);
  private cleanupFallback: (() => void) | null = null;

  readonly open = input<boolean>(false);
  readonly title = input<string>('Event QR Code');
  readonly subtitle = input<string>('');
  readonly url = input<string>('');

  readonly closed = output<void>();
  readonly dialogEl = viewChild<ElementRef<HTMLDialogElement>>('dialogEl');

  readonly matrix = computed(() => generateQrMatrix(this.url() || 'https://sangrah.app'));
  readonly viewBoxDim = computed(() => this.matrix().length + 4);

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
        if (shouldOpen && !dialog.open) {
          dialog.showModal();
        } else if (!shouldOpen && dialog.open) {
          dialog.close();
        }
      });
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

  async copyLink(): Promise<void> {
    if (!this.isBrowser) return;
    try {
      await navigator.clipboard.writeText(this.url());
      this.toast.success('Link copied to clipboard');
    } catch {
      this.toast.error('Unable to copy link automatically');
    }
  }

  downloadPng(): void {
    if (!this.isBrowser) return;
    const grid = this.matrix();
    const scale = 12;
    const margin = 2;
    const dim = (grid.length + margin * 2) * scale;
    const canvas = document.createElement('canvas');
    canvas.width = dim;
    canvas.height = dim;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, dim, dim);
    ctx.fillStyle = '#0f172a';
    for (let r = 0; r < grid.length; r++) {
      for (let c = 0; c < grid[r].length; c++) {
        if (grid[r][c]) {
          ctx.fillRect((c + margin) * scale, (r + margin) * scale, scale, scale);
        }
      }
    }
    canvas.toBlob((blob) => {
      if (!blob) return;
      const url = URL.createObjectURL(blob);
      const anchor = document.createElement('a');
      anchor.href = url;
      anchor.download = 'sangrah-qr.png';
      anchor.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    }, 'image/png');
  }

  ngOnDestroy(): void {
    this.cleanupFallback?.();
  }
}
