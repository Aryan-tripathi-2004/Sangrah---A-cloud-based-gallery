import {
  Component,
  ChangeDetectionStrategy,
  ElementRef,
  OnDestroy,
  PLATFORM_ID,
  effect,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { installDialogClosedByFallback } from '../../../features/billing/utils/billing-format.utils';

@Component({
  selector: 'app-confirm-dialog',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './confirm-dialog.component.html',
})
export class ConfirmDialogComponent implements OnDestroy {
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private cleanupFallback: (() => void) | null = null;

  readonly open = input<boolean>(false);
  readonly title = input<string>('Confirm Action');
  readonly message = input<string>('Are you sure you want to proceed?');
  readonly confirmLabel = input<string>('Confirm');
  readonly cancelLabel = input<string>('Cancel');
  readonly destructive = input<boolean>(false);

  readonly confirmed = output<void>();
  readonly cancelled = output<void>();

  readonly dialogEl = viewChild<ElementRef<HTMLDialogElement>>('dialogEl');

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
          if (typeof dialog.showModal === 'function') {
            dialog.showModal();
          } else {
            dialog.setAttribute('open', '');
          }
        } else if (!shouldOpen && dialog.open) {
          if (typeof dialog.close === 'function') {
            dialog.close('dismiss');
          } else {
            dialog.removeAttribute('open');
          }
        }
      });
    });
  }

  onDialogClose(): void {
    const dialog = this.dialogEl()?.nativeElement;
    const value = dialog?.returnValue || '';
    if (dialog) {
      dialog.returnValue = '';
    }
    if (value === 'confirm') {
      this.confirmed.emit();
    } else {
      this.cancelled.emit();
    }
  }

  ngOnDestroy(): void {
    this.cleanupFallback?.();
  }
}
