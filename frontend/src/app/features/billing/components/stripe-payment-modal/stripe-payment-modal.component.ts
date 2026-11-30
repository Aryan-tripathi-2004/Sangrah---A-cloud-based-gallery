import {
  Component,
  input,
  output,
  viewChild,
  ElementRef,
  OnInit,
  OnDestroy,
  NgZone,
  ChangeDetectionStrategy,
  PLATFORM_ID,
  afterNextRender,
  computed,
  inject,
  DestroyRef,
  signal,
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { BillingApiService } from '../../../../core/api/services/billing-api.service';
import { CheckoutSessionResponse } from '../../../../core/api/models/api.models';
import { environment } from '../../../../../environments/environment';
import { formatCurrency, installDialogClosedByFallback } from '../../utils/billing-format.utils';
import { timer, EMPTY, forkJoin, of } from 'rxjs';
import { switchMap, take, filter, catchError } from 'rxjs/operators';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { loadStripe, Stripe, StripeElements, StripePaymentElement, StripeAddressElement } from '@stripe/stripe-js';

@Component({
  selector: 'app-stripe-payment-modal',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './stripe-payment-modal.component.html',
  styles: [`
    @keyframes spin {
      to { transform: rotate(360deg); }
    }

    .animate-spin {
      animation: spin 1s linear infinite;
    }
  `]
})
export class StripePaymentModalComponent implements OnInit, OnDestroy {
  readonly invoiceId = input.required<string>();
  readonly closeModal = output<void>();
  readonly paymentSuccess = output<void>();

  readonly paymentDialogRef = viewChild<ElementRef<HTMLDialogElement>>('paymentDialogEl');
  readonly stripeContainerRef = viewChild<ElementRef<HTMLElement>>('stripeContainer');
  readonly addressContainerRef = viewChild<ElementRef<HTMLElement>>('addressContainer');

  private readonly billingApi = inject(BillingApiService);
  private readonly ngZone = inject(NgZone);
  private readonly destroyRef = inject(DestroyRef);
  private readonly platformId = inject(PLATFORM_ID);

  readonly paymentIntent = signal<CheckoutSessionResponse | null>(null);
  readonly formattedAmount = computed(() => {
    const intent = this.paymentIntent();
    return intent ? formatCurrency(intent.amount, intent.currency) : '';
  });

  stripe: Stripe | null = null;
  elements: StripeElements | null = null;
  paymentElement: StripePaymentElement | null = null;
  addressElement: StripeAddressElement | null = null;

  readonly stripeReadySignal = signal<boolean>(false);
  readonly processingSignal = signal<boolean>(false);
  readonly paymentErrorSignal = signal<string>('');
  readonly showSuccessMessageSignal = signal<boolean>(false);
  readonly showProcessingMessageSignal = signal<boolean>(false);

  private cleanupDialogFallback?: () => void;
  private isClosingViaDialog = false;

  constructor() {
    afterNextRender(() => {
      const dialog = this.paymentDialogRef()?.nativeElement;
      if (!dialog) return;
      this.cleanupDialogFallback = installDialogClosedByFallback(dialog);
      if (!dialog.open) {
        dialog.showModal();
      }
    });
  }

  ngOnInit(): void {
    if (!isPlatformBrowser(this.platformId)) {
      return;
    }

    const targetInvoiceId = this.invoiceId();
    forkJoin({
      config: this.billingApi.getStripeConfig().pipe(catchError(() => of(null))),
      checkout: this.billingApi.createCheckoutSession(targetInvoiceId),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: async ({ config, checkout }) => {
          this.paymentIntent.set(checkout);
          const stripeKey = config?.stripePublishableKey?.trim() || environment.stripePublicKey;
          if (!stripeKey || stripeKey.includes('YOUR_TEST_KEY') || config?.stripeConfigured === false) {
            this.paymentErrorSignal.set(config?.message || 'Stripe payment gateway is not configured.');
            return;
          }

          try {
            this.stripe = await loadStripe(stripeKey);
            if (!this.stripe) {
              this.paymentErrorSignal.set('Failed to initialize Stripe. Please try again.');
              return;
            }
            this.setupPaymentElements(checkout);
          } catch {
            this.paymentErrorSignal.set('Payment initialization failed. Please try again.');
          }
        },
        error: (err) => {
          this.paymentErrorSignal.set(
            `Failed to initialize payment: ${err?.error?.message || err?.message || 'Unknown error'}`
          );
        },
      });
  }

  private setupPaymentElements(paymentIntent: CheckoutSessionResponse): void {
    if (!this.stripe) {
      this.paymentErrorSignal.set('Stripe not initialized');
      return;
    }

    if (!paymentIntent?.clientSecret) {
      this.paymentErrorSignal.set('Payment session not ready. Please try again.');
      return;
    }

    try {
      this.elements = this.stripe.elements({
        clientSecret: paymentIntent.clientSecret,
        appearance: {
          theme: 'stripe',
          variables: {
            colorPrimary: '#18181b',
            colorBackground: '#ffffff',
            colorText: '#18181b',
            colorDanger: '#dc2626',
            fontFamily: 'system-ui, -apple-system, sans-serif',
            borderRadius: '8px',
            spacingUnit: '4px',
          },
        },
      });

      this.addressElement = this.elements.create('address', {
        mode: 'billing',
        defaultValues: {
          address: {
            country: 'IN',
          },
        },
      });

      const addressContainer = this.addressContainerRef()?.nativeElement;
      if (!addressContainer) {
        this.paymentErrorSignal.set('Address form setup failed. Please try again.');
        return;
      }
      this.addressElement.mount(addressContainer);

      this.paymentElement = this.elements.create('payment');
      const stripeContainer = this.stripeContainerRef()?.nativeElement;
      if (!stripeContainer) {
        this.paymentErrorSignal.set('Payment form setup failed. Please try again.');
        return;
      }
      this.paymentElement.mount(stripeContainer);
      this.stripeReadySignal.set(true);
    } catch {
      this.paymentErrorSignal.set('Failed to set up payment form. Please try again.');
    }
  }

  async confirmPayment(): Promise<void> {
    if (!this.stripe || !this.elements || this.processingSignal() || !isPlatformBrowser(this.platformId)) {
      return;
    }

    this.processingSignal.set(true);
    this.paymentErrorSignal.set('');

    try {
      await this.ngZone.run(async () => {
        const result = await this.stripe!.confirmPayment({
          elements: this.elements!,
          redirect: 'if_required',
          confirmParams: {
            return_url: `${window.location.origin}/billing?payment=success`,
          },
        });

        if (result.error) {
          this.paymentErrorSignal.set(result.error.message || 'Payment failed. Please try again.');
          this.processingSignal.set(false);
        } else {
          this.showSuccessMessageSignal.set(true);
          this.showProcessingMessageSignal.set(true);
          this.processingSignal.set(false);
          this.syncAndUpdateStatus();
        }
      });
    } catch {
      this.paymentErrorSignal.set('An unexpected error occurred. Please try again.');
      this.processingSignal.set(false);
    }
  }

  private syncAndUpdateStatus(maxAttempts: number = 5): void {
    const targetInvoiceId = this.invoiceId();
    let isPaid = false;
    timer(0, 1000).pipe(
      take(maxAttempts),
      takeUntilDestroyed(this.destroyRef),
      switchMap(() =>
        this.billingApi.syncPaymentStatus(targetInvoiceId).pipe(catchError(() => EMPTY))
      ),
      filter((status) => status?.status === 'PAID'),
      take(1)
    ).subscribe({
      next: () => {
        isPaid = true;
        this.paymentSuccess.emit();
        timer(1500)
          .pipe(takeUntilDestroyed(this.destroyRef))
          .subscribe(() => this.requestClose(true));
      },
      complete: () => {
        if (!isPaid) {
          this.pollPaymentStatus();
        }
      },
    });
  }

  private pollPaymentStatus(maxAttempts: number = 30): void {
    const targetInvoiceId = this.invoiceId();
    let isPaid = false;
    timer(0, 1000).pipe(
      take(maxAttempts),
      takeUntilDestroyed(this.destroyRef),
      switchMap(() =>
        this.billingApi.getPaymentStatus(targetInvoiceId).pipe(catchError(() => EMPTY))
      ),
      filter((status) => status?.status === 'PAID'),
      take(1)
    ).subscribe({
      next: () => {
        isPaid = true;
        this.paymentSuccess.emit();
        timer(1500)
          .pipe(takeUntilDestroyed(this.destroyRef))
          .subscribe(() => this.requestClose(true));
      },
      complete: () => {
        if (!isPaid) {
          this.requestClose(true);
        }
      },
    });
  }

  onDialogCancel(event: Event): void {
    event.preventDefault();
    if (this.processingSignal() || this.showSuccessMessageSignal()) {
      return;
    }
    this.requestClose();
  }

  onDialogClosed(): void {
    const dialog = this.paymentDialogRef()?.nativeElement;
    if (dialog) {
      dialog.returnValue = '';
    }
    if (!this.isClosingViaDialog) {
      this.closeModal.emit();
    }
    this.isClosingViaDialog = false;
  }

  requestClose(force: boolean = false): void {
    if (!force && (this.processingSignal() || this.showSuccessMessageSignal())) {
      return;
    }
    const dialog = this.paymentDialogRef()?.nativeElement;
    if (dialog?.open) {
      this.isClosingViaDialog = true;
      dialog.close('cancel');
    }
    this.closeModal.emit();
  }

  ngOnDestroy(): void {
    this.cleanupDialogFallback?.();
    this.addressElement?.destroy();
    this.paymentElement?.destroy();
    this.paymentIntent.set(null);
  }
}
