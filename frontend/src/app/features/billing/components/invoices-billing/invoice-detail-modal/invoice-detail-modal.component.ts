import { Component, ElementRef, OnDestroy, PLATFORM_ID, computed, effect, inject, input, output, viewChild, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { InvoiceDTO } from '../../../../../core/api/models/api.models';
import { formatCurrency, formatRatePerGbDay, installDialogClosedByFallback, resolveCurrencySymbol } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-invoice-detail-modal',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './invoice-detail-modal.component.html',
})
export class InvoiceDetailModalComponent implements OnDestroy {
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private cleanupFallback: (() => void) | null = null;

  readonly open = input<boolean>(false);
  readonly invoice = input<InvoiceDTO | null>(null);
  readonly loading = input<boolean>(false);
  readonly error = input<string | null>(null);
  readonly currency = input<string>('INR');

  readonly closed = output<void>();
  readonly downloadRequested = output<string>();
  readonly payRequested = output<InvoiceDTO>();

  readonly dialogRef = viewChild<ElementRef<HTMLDialogElement>>('dialogEl');

  readonly effectiveCurrency = computed(() =>
    resolveCurrencySymbol(
      this.invoice()?.currencySymbol ||
      this.invoice()?.currency ||
      this.invoice()?.charges?.currency ||
      this.currency()
    )
  );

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

  formatAmount(val: number | null | undefined): string {
    return formatCurrency(val, this.effectiveCurrency());
  }

  formatRate(rate: number | null | undefined): string {
    return formatRatePerGbDay(rate, this.effectiveCurrency());
  }

  triggerPay(inv: InvoiceDTO): void {
    const dialog = this.dialogRef()?.nativeElement;
    if (dialog?.open) {
      dialog.returnValue = 'pay';
      dialog.close('pay');
    }
    this.payRequested.emit(inv);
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
