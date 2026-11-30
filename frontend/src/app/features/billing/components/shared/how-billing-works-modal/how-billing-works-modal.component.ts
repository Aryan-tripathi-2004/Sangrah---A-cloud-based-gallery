import { Component, ElementRef, OnDestroy, PLATFORM_ID, computed, effect, inject, input, output, viewChild, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { formatRatePerGbDay, formatRatePerGbMonth, installDialogClosedByFallback, resolveCurrencySymbol } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-how-billing-works-modal',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './how-billing-works-modal.component.html',
})
export class HowBillingWorksModalComponent implements OnDestroy {
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private cleanupFallback: (() => void) | null = null;

  readonly open = input<boolean>(false);
  readonly currency = input<string>('INR');
  readonly storageRatePerGbDay = input<number>(0.033);
  readonly closed = output<void>();

  readonly dialogRef = viewChild<ElementRef<HTMLDialogElement>>('dialogEl');

  readonly currencySymbol = computed(() => resolveCurrencySymbol(this.currency()));
  readonly formattedDailyRate = computed(() => formatRatePerGbDay(this.storageRatePerGbDay(), this.currencySymbol()));
  readonly formattedMonthlyRate = computed(() => formatRatePerGbMonth(this.storageRatePerGbDay(), this.currencySymbol()));

  constructor() {
    effect(() => {
      if (!this.isBrowser) return;
      const shouldOpen = this.open();
      queueMicrotask(() => {
        const dialog = this.dialogRef()?.nativeElement;
        if (!dialog) return;
        if (!this.cleanupFallback) {
          this.cleanupFallback = installDialogClosedByFallback(dialog);
        }
        if (shouldOpen && !dialog.open) {
          dialog.showModal();
        } else if (!shouldOpen && dialog.open) {
          dialog.close('dismiss');
        }
      });
    });
  }

  onDialogClose(): void {
    const dialog = this.dialogRef()?.nativeElement;
    if (dialog) {
      dialog.returnValue = '';
    }
    this.closed.emit();
  }

  ngOnDestroy(): void {
    this.cleanupFallback?.();
  }
}
