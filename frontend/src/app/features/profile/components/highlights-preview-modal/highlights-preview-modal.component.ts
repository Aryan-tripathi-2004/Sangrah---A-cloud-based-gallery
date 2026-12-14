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
  viewChild,
} from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import {
  closeNativeDialog,
  installDialogClosedByFallback,
  syncModalDialogState,
} from '../../../billing/utils/billing-format.utils';

@Component({
  selector: 'app-highlights-preview-modal',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './highlights-preview-modal.component.html',
})
export class HighlightsPreviewModalComponent implements OnDestroy {
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  readonly open = input<boolean>(false);
  readonly closed = output<void>();

  readonly dialogEl = viewChild<ElementRef<HTMLDialogElement>>('dialogEl');
  private cleanupFallback: (() => void) | null = null;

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

  closeModal(): void {
    const dialog = this.dialogEl()?.nativeElement;
    if (dialog?.open) {
      closeNativeDialog(dialog);
    } else {
      this.closed.emit();
    }
  }

  onDialogClose(): void {
    const dialog = this.dialogEl()?.nativeElement;
    if (dialog) {
      dialog.returnValue = '';
    }
    this.closed.emit();
  }

  ngOnDestroy(): void {
    this.cleanupFallback?.();
  }
}
