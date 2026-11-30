import { Component, input, output, viewChild, ElementRef, OnDestroy, inject, PLATFORM_ID, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { UserBillingSettingsDTO } from '../../../../../core/api/services/billing-api.service';
import { installDialogClosedByFallback } from '../../../utils/billing-format.utils';

export interface NewPaymentMethodPayload {
  type: string;
  brand: string;
  last4Digits: string;
  upiId: string;
}

@Component({
  selector: 'app-settings-payment-methods',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, FormsModule],
  templateUrl: './settings-payment-methods.component.html',
})
export class SettingsPaymentMethodsComponent implements OnDestroy {
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private cleanupFallback: (() => void) | null = null;

  readonly paymentMethods = input<UserBillingSettingsDTO['paymentMethods']>([]);

  readonly addRequested = output<NewPaymentMethodPayload>();
  readonly deleteRequested = output<string>();
  readonly setDefaultRequested = output<string>();

  readonly dialogRef = viewChild<ElementRef<HTMLDialogElement>>('paymentDialogEl');

  newCardType = 'CARD';
  newBrand = 'VISA';
  newLast4 = '';
  newUpiId = '';

  openModal(): void {
    if (!this.isBrowser) return;
    const dialog = this.dialogRef()?.nativeElement;
    if (!dialog) return;
    if (!this.cleanupFallback) {
      this.cleanupFallback = installDialogClosedByFallback(dialog);
    }
    if (!dialog.open) {
      dialog.showModal();
    }
  }

  submitPayment(): void {
    this.addRequested.emit({
      type: this.newCardType,
      brand: this.newBrand,
      last4Digits: this.newLast4 || '4242',
      upiId: this.newUpiId,
    });
    this.closeModal();
  }

  closeModal(): void {
    const dialog = this.dialogRef()?.nativeElement;
    if (dialog && dialog.open) {
      dialog.returnValue = '';
      dialog.close();
    }
  }

  onDialogClose(): void {
    const dialog = this.dialogRef()?.nativeElement;
    if (dialog) dialog.returnValue = '';
  }

  ngOnDestroy(): void {
    this.cleanupFallback?.();
  }
}
