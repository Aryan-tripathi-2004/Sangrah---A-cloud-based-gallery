import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, throwError } from 'rxjs';
import { tap, catchError, shareReplay } from 'rxjs/operators';
import {
  CostEstimateDTO,
  InvoiceDTO,
  PagedResponse,
  PaginatedResponse,
  PaymentDTO,
  CheckoutSessionResponse,
  PaymentStatusResponse
} from '../models/api.models';
import {
  BillingDashboardResponse,
  StorageExplorerOverviewResponse,
  ExplorerMediaItemDTO,
  ActivityLogResponse,
  UsageAnalyticsResponse,
  UserBillingSettingsDTO,
  StorageUsageSummaryResponse,
  StripeConfigResponse
} from '../models/billing-dashboard.models';
import { SpringPageResponse } from '../../utils/pagination.utils';

import { API_BASE_URL } from '../../config/api.tokens';

export * from '../models/billing-dashboard.models';

@Injectable({ providedIn: 'root' })
export class BillingApiService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${inject(API_BASE_URL)}/api/v1/billing`;
  private stripeConfig$: Observable<StripeConfigResponse> | null = null;

  getStripeConfig(): Observable<StripeConfigResponse> {
    if (!this.stripeConfig$) {
      this.stripeConfig$ = this.http.get<StripeConfigResponse>(`${this.baseUrl}/config`).pipe(
        shareReplay({ bufferSize: 1, refCount: false }),
        catchError((err) => {
          this.stripeConfig$ = null;
          return throwError(() => err);
        })
      );
    }
    return this.stripeConfig$;
  }

  getCostEstimate(): Observable<CostEstimateDTO> {
    return this.http.get<CostEstimateDTO>(`${this.baseUrl}/cost-estimate`);
  }

  getStorageUsage(): Observable<StorageUsageSummaryResponse> {
    return this.http.get<StorageUsageSummaryResponse>(`${this.baseUrl}/storage-usage`);
  }

  private toIsoParam(value: Date | string): string {
    return value instanceof Date ? value.toISOString() : value;
  }

  getInvoices(params?: {
    page?: string;
    size?: string;
    startDate?: Date | string;
    endDate?: Date | string;
  }): Observable<PagedResponse<InvoiceDTO>> {
    let httpParams = new HttpParams();
    if (params?.page) httpParams = httpParams.set('page', params.page);
    if (params?.size) httpParams = httpParams.set('size', params.size);
    if (params?.startDate) httpParams = httpParams.set('startDate', this.toIsoParam(params.startDate));
    if (params?.endDate) httpParams = httpParams.set('endDate', this.toIsoParam(params.endDate));
    return this.http.get<PagedResponse<InvoiceDTO>>(`${this.baseUrl}/invoices`, { params: httpParams });
  }

  getInvoiceDetail(invoiceId: string): Observable<InvoiceDTO> {
    return this.http.get<InvoiceDTO>(`${this.baseUrl}/invoices/${invoiceId}`);
  }

  payInvoice(invoiceId: string): Observable<{ sessionUrl?: string; message?: string }> {
    return this.http.post<{ sessionUrl?: string; message?: string }>(`${this.baseUrl}/invoices/${invoiceId}/pay`, {});
  }

  getPaymentHistory(
    page: number = 0,
    size: number = 10,
    startDate?: Date | string,
    endDate?: Date | string
  ): Observable<PaginatedResponse<PaymentDTO>> {
    let params = new HttpParams().set('page', page.toString()).set('size', size.toString());
    if (startDate) params = params.set('startDate', this.toIsoParam(startDate));
    if (endDate) params = params.set('endDate', this.toIsoParam(endDate));
    return this.http.get<PaginatedResponse<PaymentDTO>>(`${this.baseUrl}/payments`, { params });
  }

  getBillingSummary(yearMonth: string): Observable<unknown> {
    return this.http.get(`${this.baseUrl}/monthly/${yearMonth}/summary`);
  }

  createCheckoutSession(invoiceId: string): Observable<CheckoutSessionResponse> {
    return this.http.post<CheckoutSessionResponse>(`${this.baseUrl}/payments/${invoiceId}/checkout`, {});
  }

  getPaymentStatus(invoiceId: string): Observable<PaymentStatusResponse> {
    return this.http.get<PaymentStatusResponse>(`${this.baseUrl}/payments/${invoiceId}/status`);
  }

  syncPaymentStatus(invoiceId: string): Observable<PaymentStatusResponse> {
    return this.http.post<PaymentStatusResponse>(`${this.baseUrl}/payments/${invoiceId}/sync`, {}).pipe(
      catchError((err) => throwError(() => err))
    );
  }

  downloadInvoicePDF(invoiceId: string): Observable<Blob> {
    return this.http.get(`${this.baseUrl}/invoices/${invoiceId}/pdf`, { responseType: 'blob' }).pipe(
      catchError((err) => throwError(() => err))
    );
  }

  getComprehensiveDashboard(startDate?: Date, endDate?: Date): Observable<BillingDashboardResponse> {
    let params = new HttpParams();
    if (startDate) params = params.set('startDate', startDate.toISOString());
    if (endDate) params = params.set('endDate', endDate.toISOString());
    return this.http.get<BillingDashboardResponse>(`${this.baseUrl}/dashboard/comprehensive`, { params });
  }

  getEventBreakdownPage(options: {
    startDate?: Date;
    endDate?: Date;
    search?: string;
    page?: number;
    size?: number;
  } = {}): Observable<SpringPageResponse<BillingDashboardResponse['eventBreakdown'][number]>> {
    let params = new HttpParams()
      .set('page', (options.page ?? 0).toString())
      .set('size', (options.size ?? 15).toString());
    if (options.startDate) params = params.set('startDate', options.startDate.toISOString());
    if (options.endDate) params = params.set('endDate', options.endDate.toISOString());
    if (options.search) params = params.set('search', options.search);
    return this.http.get<SpringPageResponse<BillingDashboardResponse['eventBreakdown'][number]>>(
      `${this.baseUrl}/dashboard/events`,
      { params }
    );
  }

  getEventContributorsPage(
    eventId: string,
    options: { startDate?: Date; endDate?: Date; page?: number; size?: number } = {}
  ): Observable<SpringPageResponse<NonNullable<BillingDashboardResponse['eventBreakdown'][number]['contributors']>[number]>> {
    let params = new HttpParams()
      .set('page', (options.page ?? 0).toString())
      .set('size', (options.size ?? 15).toString());
    if (options.startDate) params = params.set('startDate', options.startDate.toISOString());
    if (options.endDate) params = params.set('endDate', options.endDate.toISOString());
    return this.http.get<SpringPageResponse<NonNullable<BillingDashboardResponse['eventBreakdown'][number]['contributors']>[number]>>(
      `${this.baseUrl}/dashboard/events/${eventId}/contributors`,
      { params }
    );
  }

  getExplorerOverview(startDate?: Date, endDate?: Date): Observable<StorageExplorerOverviewResponse> {
    let params = new HttpParams();
    if (startDate) params = params.set('startDate', startDate.toISOString());
    if (endDate) params = params.set('endDate', endDate.toISOString());
    return this.http.get<StorageExplorerOverviewResponse>(`${this.baseUrl}/dashboard/explorer`, { params });
  }

  getExplorerItems(options: {
    folderType?: string;
    folderRefId?: string;
    startDate?: Date;
    endDate?: Date;
    page?: number;
    size?: number;
    search?: string;
    mediaType?: string;
    tag?: string;
    minSize?: number;
    maxSize?: number;
  }): Observable<SpringPageResponse<ExplorerMediaItemDTO>> {
    let params = new HttpParams()
      .set('folderType', options.folderType || 'ALL')
      .set('page', (options.page ?? 0).toString())
      .set('size', (options.size ?? 20).toString());

    if (options.folderRefId) params = params.set('folderRefId', options.folderRefId);
    if (options.startDate) params = params.set('startDate', options.startDate.toISOString());
    if (options.endDate) params = params.set('endDate', options.endDate.toISOString());
    if (options.search) params = params.set('search', options.search);
    if (options.mediaType) params = params.set('mediaType', options.mediaType);
    if (options.tag) params = params.set('tag', options.tag);
    if (options.minSize) params = params.set('minSize', options.minSize.toString());
    if (options.maxSize) params = params.set('maxSize', options.maxSize.toString());

    return this.http.get<SpringPageResponse<ExplorerMediaItemDTO>>(
      `${this.baseUrl}/dashboard/explorer/items`,
      { params }
    );
  }

  restoreMedia(mediaId: string): Observable<{ message: string }> {
    return this.http.post<{ message: string }>(`${this.baseUrl}/dashboard/explorer/restore/${mediaId}`, {});
  }

  permanentlyDeleteMedia(mediaId: string): Observable<{ message: string }> {
    return this.http.delete<{ message: string }>(`${this.baseUrl}/dashboard/explorer/permanent/${mediaId}`);
  }

  getActivityLogs(options: {
    filterPill?: string;
    startDate?: Date;
    endDate?: Date;
    page?: number;
    size?: number;
    search?: string;
    eventId?: string;
    action?: string;
    actorUserId?: string;
  }): Observable<ActivityLogResponse> {
    let params = new HttpParams()
      .set('filterPill', options.filterPill || 'ALL')
      .set('page', (options.page ?? 0).toString())
      .set('size', (options.size ?? 20).toString());

    if (options.startDate) params = params.set('startDate', options.startDate.toISOString());
    if (options.endDate) params = params.set('endDate', options.endDate.toISOString());
    if (options.search) params = params.set('search', options.search);
    if (options.eventId) params = params.set('eventId', options.eventId);
    if (options.action) params = params.set('action', options.action);
    if (options.actorUserId) params = params.set('actorUserId', options.actorUserId);

    return this.http.get<ActivityLogResponse>(`${this.baseUrl}/dashboard/activity`, { params });
  }

  getAnalytics(tab: string, startDate?: Date, endDate?: Date): Observable<UsageAnalyticsResponse> {
    let params = new HttpParams().set('tab', tab);
    if (startDate) params = params.set('startDate', startDate.toISOString());
    if (endDate) params = params.set('endDate', endDate.toISOString());
    return this.http.get<UsageAnalyticsResponse>(`${this.baseUrl}/dashboard/analytics`, { params });
  }

  getAnalyticsContributorsPage(options: {
    startDate?: Date;
    endDate?: Date;
    page?: number;
    size?: number;
  } = {}): Observable<SpringPageResponse<UsageAnalyticsResponse['contributors'][number]>> {
    let params = new HttpParams()
      .set('page', (options.page ?? 0).toString())
      .set('size', (options.size ?? 15).toString());
    if (options.startDate) params = params.set('startDate', options.startDate.toISOString());
    if (options.endDate) params = params.set('endDate', options.endDate.toISOString());
    return this.http.get<SpringPageResponse<UsageAnalyticsResponse['contributors'][number]>>(
      `${this.baseUrl}/dashboard/analytics/contributors`,
      { params }
    );
  }

  exportCsv(startDate?: Date, endDate?: Date): Observable<Blob> {
    let params = new HttpParams();
    if (startDate) params = params.set('startDate', startDate.toISOString());
    if (endDate) params = params.set('endDate', endDate.toISOString());
    return this.http.get(`${this.baseUrl}/dashboard/export/csv`, { params, responseType: 'blob' });
  }

  getSettings(): Observable<UserBillingSettingsDTO> {
    return this.http.get<UserBillingSettingsDTO>(`${this.baseUrl}/settings`);
  }

  updateSettings(settings: Partial<UserBillingSettingsDTO>): Observable<UserBillingSettingsDTO> {
    return this.http.put<UserBillingSettingsDTO>(`${this.baseUrl}/settings`, settings);
  }

  addPaymentMethod(request: {
    type: string;
    brand?: string;
    last4Digits?: string;
    upiId?: string;
    expiryMonth?: number;
    expiryYear?: number;
    isDefault?: boolean;
    stripePaymentMethodId?: string;
  }): Observable<UserBillingSettingsDTO> {
    return this.http.post<UserBillingSettingsDTO>(`${this.baseUrl}/settings/payment-methods`, request);
  }

  deletePaymentMethod(paymentMethodId: string): Observable<UserBillingSettingsDTO> {
    return this.http.delete<UserBillingSettingsDTO>(`${this.baseUrl}/settings/payment-methods/${paymentMethodId}`);
  }

  setDefaultPaymentMethod(paymentMethodId: string): Observable<UserBillingSettingsDTO> {
    return this.http.put<UserBillingSettingsDTO>(`${this.baseUrl}/settings/payment-methods/${paymentMethodId}/default`, {});
  }
}
