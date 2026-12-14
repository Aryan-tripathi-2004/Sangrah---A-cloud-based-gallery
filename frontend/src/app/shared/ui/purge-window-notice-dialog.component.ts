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
import { formatIstTimeRemaining } from '../../core/errors/purge-window.util';
import { installDialogClosedByFallback } from '../../features/billing/utils/billing-format.utils';

@Component({
  selector: 'app-purge-window-notice-dialog',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './purge-window-notice-dialog.component.html',
})
export class PurgeWindowNoticeDialogComponent implements OnDestroy {
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private cleanupFallback: (() => void) | null = null;
  private timer: ReturnType<typeof setInterval> | null = null;

  readonly open = input<boolean>(false);
  readonly message = input<string>('');
  readonly resumesAt = input<string | undefined>(undefined);
  readonly allowPermanentDeleteNow = input<boolean>(false);

  readonly closed = output<void>();
  readonly permanentDeleteRequested = output<void>();

  readonly dialogEl = viewChild<ElementRef<HTMLDialogElement>>('dialogEl');
  readonly countdown = signal<string>('12:00 AM IST');

  constructor() {
    effect(() => {
      if (!this.isBrowser) return;
      const shouldOpen = this.open();
      this.countdown.set(formatIstTimeRemaining(this.resumesAt()));
      if (this.timer) {
        clearInterval(this.timer);
        this.timer = null;
      }
      if (shouldOpen) {
        this.timer = setInterval(() => {
          this.countdown.set(formatIstTimeRemaining(this.resumesAt()));
        }, 1000);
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

  closeDialog(): void {
    this.dialogEl()?.nativeElement.close('dismiss');
  }

  triggerPermanentDelete(): void {
    this.dialogEl()?.nativeElement.close('permanent');
    this.permanentDeleteRequested.emit();
  }

  onDialogClose(): void {
    const dialog = this.dialogEl()?.nativeElement;
    if (dialog) dialog.returnValue = '';
    this.closed.emit();
  }

  ngOnDestroy(): void {
    if (this.timer) clearInterval(this.timer);
    this.cleanupFallback?.();
  }
}
