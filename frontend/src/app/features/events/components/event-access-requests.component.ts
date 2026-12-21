import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AccessRequestResponse, AccessRequestsResponse } from '../../../core/api/models/api.models';
import { EventApiService } from '../../../core/api/services/event-api.service';
import { extractErrorMessage } from '../../../core/errors/api-error.model';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog/confirm-dialog.component';
import { UserAvatarComponent } from '../../../shared/components/user-avatar/user-avatar.component';
import { UiToastService } from '../../../shared/ui/toast.service';

type RequestTabStatus = 'PENDING' | 'APPROVED';

interface TabState {
  items: AccessRequestResponse[];
  page: number;
  totalElements: number;
  hasMore: boolean;
  loaded: boolean;
  loading: boolean;
  loadingMore: boolean;
}

function createInitialTabState(): TabState {
  return {
    items: [],
    page: 0,
    totalElements: 0,
    hasMore: false,
    loaded: false,
    loading: false,
    loadingMore: false,
  };
}

@Component({
  selector: 'app-event-access-requests',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, FormsModule, UserAvatarComponent, ConfirmDialogComponent],
  templateUrl: './event-access-requests.component.html',
})
export class EventAccessRequestsComponent implements OnInit {
  readonly eventId = input.required<string>();
  readonly requestsUpdated = output<void>();

  private readonly api = inject(EventApiService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly pageSize = 50;
  readonly filterStatus = signal<RequestTabStatus>('PENDING');
  readonly pendingState = signal<TabState>(createInitialTabState());
  readonly approvedState = signal<TabState>(createInitialTabState());
  readonly pendingCount = signal(0);
  readonly approvedCount = signal(0);

  readonly processingId = signal<string | null>(null);
  readonly approveFormId = signal<string | null>(null);
  readonly approveDuration = signal<'FOREVER' | 'UNTIL_DATE'>('FOREVER');
  readonly approveUntilDate = signal<string>('');
  readonly minDate = signal<string>('');

  readonly rejectFormId = signal<string | null>(null);
  readonly rejectionReason = signal<string>('');
  readonly pendingRevokeId = signal<string | null>(null);

  readonly activeState = computed(() =>
    this.filterStatus() === 'PENDING' ? this.pendingState() : this.approvedState()
  );
  readonly filteredRequests = computed(() => this.activeState().items);
  readonly totalElements = computed(() => this.activeState().totalElements);
  readonly hasMore = computed(() => this.activeState().hasMore);
  readonly loading = computed(() => this.activeState().loading);
  readonly loadingMore = computed(() => this.activeState().loadingMore);

  ngOnInit(): void {
    const d = new Date();
    const yyyy = d.getFullYear();
    const mm = String(d.getMonth() + 1).padStart(2, '0');
    const dd = String(d.getDate()).padStart(2, '0');
    this.minDate.set(`${yyyy}-${mm}-${dd}`);
    this.loadTab('PENDING', 0, false);
  }

  switchTab(status: RequestTabStatus): void {
    this.filterStatus.set(status);
    if (!this.tabSignal(status)().loaded && !this.tabSignal(status)().loading) {
      this.loadTab(status, 0, false);
    }
  }

  loadTab(status: RequestTabStatus, pageIndex = 0, append = false): void {
    const id = this.eventId();
    if (!id) return;

    const target = this.tabSignal(status);
    target.update((prev) => ({
      ...prev,
      loading: !append,
      loadingMore: append,
    }));

    this.api
      .getEventAccessRequestsPage(id, pageIndex, this.pageSize, status)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res: AccessRequestsResponse) => {
          const normalized = (res.requests || []).map((r) => ({
            ...r,
            status: (r.status || '').toString().toUpperCase() as AccessRequestResponse['status'],
          }));

          target.update((prev) => {
            const merged = append ? this.mergeUnique(prev.items, normalized) : normalized;
            const totalElements = res.totalElements ?? merged.length;
            return {
              items: merged,
              page: res.page ?? pageIndex,
              totalElements,
              hasMore: Boolean(res.hasMore),
              loaded: true,
              loading: false,
              loadingMore: false,
            };
          });

          if (typeof res.pendingCount === 'number') {
            this.pendingCount.set(res.pendingCount);
          } else if (status === 'PENDING' && typeof res.totalElements === 'number') {
            this.pendingCount.set(res.totalElements);
          }

          if (typeof res.approvedCount === 'number') {
            this.approvedCount.set(res.approvedCount);
          } else if (status === 'APPROVED' && typeof res.totalElements === 'number') {
            this.approvedCount.set(res.totalElements);
          }
        },
        error: (err) => {
          target.update((prev) => ({ ...prev, loading: false, loadingMore: false }));
          this.toast.error(extractErrorMessage(err, 'Failed to load access requests.'));
        },
      });
  }

  loadMore(): void {
    const status = this.filterStatus();
    const state = this.tabSignal(status)();
    if (!state.hasMore || state.loading || state.loadingMore) {
      return;
    }
    // Re-align offset with remaining loaded items so in-place removals never skip records.
    const nextPage = Math.floor(state.items.length / this.pageSize);
    this.loadTab(status, nextPage, true);
  }

  openApproveForm(requestId: string): void {
    this.approveFormId.set(requestId);
    this.approveDuration.set('FOREVER');
    this.approveUntilDate.set('');
    this.rejectFormId.set(null);
  }

  confirmApprove(requestId: string): void {
    this.processingId.set(requestId);
    const payload: { approvalDuration: string; accessExpiresAt?: string } = {
      approvalDuration: this.approveDuration(),
    };
    if (this.approveDuration() === 'UNTIL_DATE') {
      if (!this.approveUntilDate()) {
        this.toast.warning('Please select an expiration date.');
        this.processingId.set(null);
        return;
      }
      const selected = new Date(this.approveUntilDate());
      const today = new Date();
      const selStart = new Date(selected.getFullYear(), selected.getMonth(), selected.getDate());
      const todayStart = new Date(today.getFullYear(), today.getMonth(), today.getDate());
      if (selStart < todayStart) {
        this.toast.warning('Expiry date cannot be in the past.');
        this.processingId.set(null);
        return;
      }
      const endOfDay = new Date(selected.getFullYear(), selected.getMonth(), selected.getDate(), 23, 59, 59, 999);
      payload.accessExpiresAt = endOfDay.toISOString();
    }

    this.api
      .updateAccessRequestStatus(this.eventId(), requestId, 'APPROVED', payload)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.approveFormId.set(null);
          this.processingId.set(null);
          this.toast.success('Access approved.');
          this.applyModerationResult(requestId, 'APPROVED');
          this.requestsUpdated.emit();
        },
        error: (err) => {
          this.processingId.set(null);
          this.toast.error(extractErrorMessage(err, 'Failed to approve access request.'));
        },
      });
  }

  openRejectForm(requestId: string): void {
    this.rejectFormId.set(requestId);
    this.rejectionReason.set('');
    this.approveFormId.set(null);
  }

  confirmReject(requestId: string): void {
    this.processingId.set(requestId);
    const reason = this.rejectionReason().trim();
    const payload = reason ? { reason } : {};

    this.api
      .updateAccessRequestStatus(this.eventId(), requestId, 'REJECTED', payload)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.rejectFormId.set(null);
          this.processingId.set(null);
          this.toast.info('Access request rejected.');
          this.applyModerationResult(requestId, 'REJECTED');
          this.requestsUpdated.emit();
        },
        error: (err) => {
          this.processingId.set(null);
          this.toast.error(extractErrorMessage(err, 'Failed to reject access request.'));
        },
      });
  }

  promptRevoke(requestId: string): void {
    this.pendingRevokeId.set(requestId);
  }

  confirmRevoke(): void {
    const requestId = this.pendingRevokeId();
    if (!requestId) return;
    this.pendingRevokeId.set(null);
    this.processingId.set(requestId);

    this.api
      .updateAccessRequestStatus(this.eventId(), requestId, 'REVOKED')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.processingId.set(null);
          this.toast.info('Guest access revoked.');
          this.applyModerationResult(requestId, 'REVOKED');
          this.requestsUpdated.emit();
        },
        error: (err) => {
          this.processingId.set(null);
          this.toast.error(extractErrorMessage(err, 'Failed to revoke access.'));
        },
      });
  }

  private applyModerationResult(requestId: string, action: 'APPROVED' | 'REJECTED' | 'REVOKED'): void {
    if (action === 'REVOKED') {
      this.removeItemFromTab(this.approvedState, requestId);
      this.approvedCount.update((c) => Math.max(0, c - 1));
      return;
    }

    this.removeItemFromTab(this.pendingState, requestId);
    this.pendingCount.update((c) => Math.max(0, c - 1));

    if (action === 'APPROVED') {
      this.approvedCount.update((c) => c + 1);
      // Mark Approved tab dirty so switching to it fetches the newly approved guest at the top.
      this.approvedState.update((prev) => ({
        ...prev,
        loaded: false,
        totalElements: prev.totalElements + 1,
      }));
    }
  }

  private removeItemFromTab(
    target: ReturnType<EventAccessRequestsComponent['tabSignal']>,
    requestId: string
  ): void {
    target.update((prev) => {
      const nextItems = prev.items.filter((r) => r.requestId !== requestId);
      const removed = nextItems.length !== prev.items.length;
      const nextTotal = removed ? Math.max(0, prev.totalElements - 1) : prev.totalElements;
      return {
        ...prev,
        items: nextItems,
        totalElements: nextTotal,
        hasMore: prev.hasMore && nextItems.length < nextTotal,
      };
    });
  }

  private mergeUnique(
    existing: AccessRequestResponse[],
    incoming: AccessRequestResponse[]
  ): AccessRequestResponse[] {
    const seen = new Set(existing.map((r) => r.requestId));
    return [...existing, ...incoming.filter((r) => !seen.has(r.requestId))];
  }

  private tabSignal(status: RequestTabStatus) {
    return status === 'PENDING' ? this.pendingState : this.approvedState;
  }
}
