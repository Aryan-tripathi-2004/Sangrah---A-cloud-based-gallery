import { Component, DestroyRef, inject, signal, computed, input, effect, untracked, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { BillingApiService, BillingDashboardResponse, StripeConfigResponse } from '../../../../core/api/services/billing-api.service';
import { InvoiceDTO, PaymentDTO } from '../../../../core/api/models/api.models';
import { appendUniqueByKey, normalizeSpringPage } from '../../../../core/utils/pagination.utils';
import { StripePaymentModalComponent } from '../stripe-payment-modal/stripe-payment-modal.component';
import { InvoiceDetailModalComponent } from './invoice-detail-modal/invoice-detail-modal.component';
import { DateRangeSelection } from '../../../../shared/components/date-range-picker/date-range-picker.component';
import { InfiniteScrollTriggerComponent } from '../../../../shared/components/infinite-scroll-trigger/infinite-scroll-trigger.component';
import { formatCurrency, formatRatePerGbDay, formatRatePerGbMonth, resolveBillingErrorMessage, resolveCurrencySymbol } from '../../utils/billing-format.utils';
import { UiToastService } from '../../../../shared/ui/toast.service';

@Component({
  selector: 'app-invoices-billing',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, StripePaymentModalComponent, InvoiceDetailModalComponent, InfiniteScrollTriggerComponent],
  templateUrl: './invoices-billing.component.html',
})
export class InvoicesBillingComponent {
  private readonly billingApi = inject(BillingApiService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);
  private listGen = 0;
  private detailGen = 0;
  private initialized = false;

  readonly dateRange = input<DateRangeSelection | null>(null);

  readonly isLoading = signal<boolean>(true);
  readonly isLoadingMore = signal<boolean>(false);
  readonly errorMessage = signal<string | null>(null);
  readonly activeView = signal<'INVOICES' | 'HISTORY'>('INVOICES');
  readonly invoices = signal<InvoiceDTO[]>([]);
  readonly invoicesPage = signal<number>(0);
  readonly invoicesTotal = signal<number>(0);
  readonly hasMoreInvoices = signal<boolean>(false);

  readonly payments = signal<PaymentDTO[]>([]);
  readonly paymentsPage = signal<number>(0);
  readonly paymentsTotal = signal<number>(0);
  readonly hasMorePayments = signal<boolean>(false);

  readonly pageSize = 15;
  readonly dashboardData = signal<BillingDashboardResponse | null>(null);
  readonly stripeConfig = signal<StripeConfigResponse | null>(null);

  readonly currencySymbol = computed(() =>
    resolveCurrencySymbol(
      this.dashboardData()?.billingRail?.currencySymbol ||
      this.dashboardData()?.billingRail?.currency ||
      this.stripeConfig()?.currencySymbol ||
      this.stripeConfig()?.currency
    )
  );
  readonly dailyRate = computed(() =>
    this.dashboardData()?.billingRail?.storageRate ??
    this.stripeConfig()?.storageRatePerGbDay ??
    0.033
  );
  readonly formattedDailyRate = computed(() =>
    formatRatePerGbDay(this.dailyRate(), this.currencySymbol())
  );
  readonly formattedMonthlyRate = computed(() =>
    formatRatePerGbMonth(this.dailyRate(), this.currencySymbol())
  );

  // Stripe Modal state
  readonly showStripeModal = signal<boolean>(false);
  readonly selectedInvoiceForPayment = signal<InvoiceDTO | null>(null);

  // Invoice Detail Modal state
  readonly showDetailModal = signal<boolean>(false);
  readonly selectedInvoiceDetail = signal<InvoiceDTO | null>(null);
  readonly isDetailLoading = signal<boolean>(false);
  readonly detailError = signal<string | null>(null);

  constructor() {
    effect(() => {
      this.dateRange();
      untracked(() => {
        if (!this.initialized) {
          this.initialized = true;
          this.loadInvoices(0, false);
          this.loadDashboard();
          this.loadRateConfig();
          return;
        }
        if (this.activeView() === 'INVOICES') {
          this.loadInvoices(0, false);
        } else {
          this.loadPayments(0, false);
        }
        this.loadDashboard();
      });
    });
  }

  private loadRateConfig(): void {
    this.billingApi.getStripeConfig()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (cfg) => this.stripeConfig.set(cfg),
        error: () => {}
      });
  }

  loadDashboard(): void {
    const range = this.dateRange();
    this.billingApi.getComprehensiveDashboard(range?.startDate, range?.endDate)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => this.dashboardData.set(res),
        error: () => {}
      });
  }

  loadInvoices(page: number = 0, append: boolean = false): void {
    const gen = append ? this.listGen : ++this.listGen;
    if (append) {
      this.isLoadingMore.set(true);
    } else {
      this.errorMessage.set(null);
      this.isLoading.set(true);
      this.isLoadingMore.set(false);
      this.invoicesPage.set(0);
      this.invoices.set([]);
    }

    const range = this.dateRange();
    this.billingApi.getInvoices({
      page: page.toString(),
      size: this.pageSize.toString(),
      ...(range?.startDate ? { startDate: range.startDate } : {}),
      ...(range?.endDate ? { endDate: range.endDate } : {}),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => {
          if (gen !== this.listGen) {
            return;
          }
          const normalized = normalizeSpringPage(res, page, this.pageSize);
          if (append) {
            this.invoices.update((prev) => appendUniqueByKey(prev, normalized.items, (inv) => inv.id));
          } else {
            this.invoices.set(normalized.items);
          }
          this.invoicesPage.set(normalized.pageNumber);
          this.invoicesTotal.set(normalized.totalElements);
          this.hasMoreInvoices.set(normalized.hasMore);
          this.isLoading.set(false);
          this.isLoadingMore.set(false);
        },
        error: (err) => {
          if (gen !== this.listGen) {
            return;
          }
          if (!append) {
            this.errorMessage.set(resolveBillingErrorMessage(err, 'Unable to load invoices right now.'));
          }
          this.isLoading.set(false);
          this.isLoadingMore.set(false);
        }
      });
  }

  loadPayments(page: number = 0, append: boolean = false): void {
    const gen = append ? this.listGen : ++this.listGen;
    if (append) {
      this.isLoadingMore.set(true);
    } else {
      this.errorMessage.set(null);
      this.isLoading.set(true);
      this.isLoadingMore.set(false);
      this.paymentsPage.set(0);
      this.payments.set([]);
    }

    const range = this.dateRange();
    this.billingApi.getPaymentHistory(page, this.pageSize, range?.startDate, range?.endDate)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => {
          if (gen !== this.listGen) {
            return;
          }
          const normalized = normalizeSpringPage(res, page, this.pageSize);
          if (append) {
            this.payments.update((prev) => appendUniqueByKey(prev, normalized.items, (p) => p.id));
          } else {
            this.payments.set(normalized.items);
          }
          this.paymentsPage.set(normalized.pageNumber);
          this.paymentsTotal.set(normalized.totalElements);
          this.hasMorePayments.set(normalized.hasMore);
          this.isLoading.set(false);
          this.isLoadingMore.set(false);
        },
        error: (err) => {
          if (gen !== this.listGen) {
            return;
          }
          if (!append) {
            this.errorMessage.set(resolveBillingErrorMessage(err, 'Unable to load payment history right now.'));
          }
          this.isLoading.set(false);
          this.isLoadingMore.set(false);
        }
      });
  }

  retryActiveView(): void {
    this.errorMessage.set(null);
    this.loadDashboard();
    if (this.activeView() === 'INVOICES') {
      this.loadInvoices(0, false);
    } else {
      this.loadPayments(0, false);
    }
  }

  loadMoreInvoices(): void {
    if (!this.hasMoreInvoices() || this.isLoading() || this.isLoadingMore()) {
      return;
    }
    this.loadInvoices(this.invoicesPage() + 1, true);
  }

  loadMorePayments(): void {
    if (!this.hasMorePayments() || this.isLoading() || this.isLoadingMore()) {
      return;
    }
    this.loadPayments(this.paymentsPage() + 1, true);
  }

  setView(view: 'INVOICES' | 'HISTORY'): void {
    this.activeView.set(view);
    if (view === 'INVOICES') this.loadInvoices(0, false);
    else this.loadPayments(0, false);
  }

  openPaymentModal(invoice: InvoiceDTO): void {
    this.selectedInvoiceForPayment.set(invoice);
    this.showStripeModal.set(true);
  }

  closePaymentModal(): void {
    this.showStripeModal.set(false);
    this.selectedInvoiceForPayment.set(null);
  }

  openInvoiceDetail(invoice: InvoiceDTO): void {
    const id = invoice.invoiceId || invoice.id;
    const gen = ++this.detailGen;
    this.detailError.set(null);
    this.selectedInvoiceDetail.set(invoice);
    this.showDetailModal.set(true);
    if (!id) {
      return;
    }
    this.isDetailLoading.set(true);
    this.billingApi.getInvoiceDetail(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (detail) => {
          if (gen !== this.detailGen) return;
          this.selectedInvoiceDetail.set(detail);
          this.isDetailLoading.set(false);
        },
        error: (err) => {
          if (gen !== this.detailGen) return;
          this.detailError.set(resolveBillingErrorMessage(err, 'Unable to refresh invoice details right now.'));
          this.isDetailLoading.set(false);
        },
      });
  }

  closeInvoiceDetail(): void {
    ++this.detailGen;
    this.showDetailModal.set(false);
    this.selectedInvoiceDetail.set(null);
    this.isDetailLoading.set(false);
    this.detailError.set(null);
  }

  onPaymentSuccess(): void {
    this.closePaymentModal();
    this.loadInvoices(0, false);
    this.loadPayments(0, false);
  }

  downloadPdf(invoiceId: string): void {
    if (!invoiceId || typeof window === 'undefined') return;
    this.billingApi.downloadInvoicePDF(invoiceId).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (blob) => {
        const url = window.URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = `invoice-${invoiceId}.pdf`;
        document.body.appendChild(link);
        link.click();
        link.remove();
        window.URL.revokeObjectURL(url);
      },
      error: (err) => {
        this.toast.error(resolveBillingErrorMessage(err, 'Failed to download invoice PDF.'));
      }
    });
  }

  formatCurrency(amt: number | null | undefined, currency?: string | null): string {
    return formatCurrency(amt, currency || this.currencySymbol());
  }
}
