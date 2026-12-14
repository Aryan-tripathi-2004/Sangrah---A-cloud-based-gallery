import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  HostListener,
  OnInit,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AccessStatusResponse, Event } from '../../../core/api/models/api.models';
import { EventApiService } from '../../../core/api/services/event-api.service';
import { extractErrorMessage } from '../../../core/errors/api-error.model';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog/confirm-dialog.component';
import { UiToastService } from '../../../shared/ui/toast.service';

@Component({
  selector: 'app-event-access-request',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, FormsModule, ConfirmDialogComponent],
  templateUrl: './event-access-request.component.html',
})
export class EventAccessRequestComponent implements OnInit {
  readonly eventId = input.required<string>();
  readonly event = input<Event | null>(null);
  readonly autoOpen = input<boolean>(false);
  readonly hideButton = input<boolean>(false);

  readonly requestSubmitted = output<void>();
  readonly requestWithdrawn = output<void>();

  private readonly api = inject(EventApiService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly showRequestButton = signal(false);
  readonly shouldShowComponent = signal(false);
  readonly showRequestForm = signal(false);
  readonly showReRequestForm = signal(false);
  readonly confirmWithdrawOpen = signal(false);

  readonly requestMessage = signal('');
  readonly reRequestMessage = signal('');
  readonly isSubmitting = signal(false);
  readonly requestStatus = signal('none');
  readonly errorMessage = signal('');
  readonly requestCreatedAt = signal<Date | null>(null);
  readonly expiresAt = signal<string | null>(null);
  readonly rejectionReason = signal('');
  readonly revokedAt = signal<string | null>(null);

  get isModalMode(): boolean {
    return this.hideButton() || this.autoOpen();
  }

  @HostListener('document:keydown.escape', ['$event'])
  onEscape(ev: globalThis.Event): void {
    if (this.showRequestForm() || this.showReRequestForm()) {
      ev.preventDefault();
      this.closeForm();
    }
  }

  ngOnInit(): void {
    this.checkAccessStatus();
  }

  openRequestForm(): void {
    this.requestMessage.set('');
    this.showRequestForm.set(true);
  }

  closeForm(): void {
    this.showRequestForm.set(false);
    this.showReRequestForm.set(false);
    if (this.hideButton()) {
      this.requestWithdrawn.emit();
    }
  }

  checkAccessStatus(): void {
    const id = this.eventId();
    if (!id) return;

    this.api
      .getAccessStatus(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (status: AccessStatusResponse) => {
          const rawStatus = (status.status || 'none').toString().toLowerCase();
          this.requestStatus.set(rawStatus);
          this.showRequestButton.set(status.showRequestButton === true || status.showRequestButton === 'true');
          this.shouldShowComponent.set(true);
          this.errorMessage.set('');

          this.requestCreatedAt.set(status.createdAt ? new Date(status.createdAt) : null);
          this.expiresAt.set(status.expiresAt || null);
          this.rejectionReason.set(status.rejectionReason || '');
          this.revokedAt.set(status.revokedAt || null);

          if (this.isModalMode && rawStatus !== 'pending' && rawStatus !== 'approved') {
            this.showRequestForm.set(true);
          }
          if (this.autoOpen() && rawStatus === 'none' && this.showRequestButton()) {
            this.openRequestForm();
          }
        },
        error: (err) => {
          if (err?.status === 404) {
            this.errorMessage.set('');
            this.requestStatus.set('none');
            this.showRequestButton.set(true);
            this.shouldShowComponent.set(true);
            this.showRequestForm.set(this.isModalMode);
            if (this.autoOpen()) {
              this.openRequestForm();
            }
          } else {
            this.errorMessage.set('Unable to verify access status. Please try again.');
            this.requestStatus.set('error');
            this.showRequestButton.set(false);
            this.shouldShowComponent.set(false);
            this.showRequestForm.set(false);
            this.showReRequestForm.set(false);
          }
        },
      });
  }

  submitRequest(): void {
    this.isSubmitting.set(true);
    const id = this.eventId();
    const msg = this.requestMessage().trim() || undefined;
    const request$ = ['expired', 'revoked', 'rejected'].includes(this.requestStatus())
      ? this.api.reRequestAccess(id, msg)
      : this.api.requestEventAccess(id, msg);

    request$.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.requestStatus.set('pending');
        this.requestCreatedAt.set(new Date());
        this.showRequestForm.set(false);
        this.showReRequestForm.set(false);
        this.requestMessage.set('');
        this.isSubmitting.set(false);
        this.toast.success('Access request sent to the event owner.');
        this.requestSubmitted.emit();
      },
      error: (err) => {
        this.isSubmitting.set(false);
        this.toast.error(extractErrorMessage(err, 'Failed to submit access request.'));
      },
    });
  }

  submitReRequest(): void {
    this.isSubmitting.set(true);
    const id = this.eventId();
    const msg = this.reRequestMessage().trim() || undefined;

    this.api
      .reRequestAccess(id, msg)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.requestStatus.set('pending');
          this.showReRequestForm.set(false);
          this.reRequestMessage.set('');
          this.isSubmitting.set(false);
          this.toast.success('Access request resent to the event owner.');
          this.requestSubmitted.emit();
        },
        error: (err) => {
          this.isSubmitting.set(false);
          this.toast.error(extractErrorMessage(err, 'Failed to resend access request.'));
        },
      });
  }

  promptWithdraw(): void {
    this.confirmWithdrawOpen.set(true);
  }

  confirmWithdraw(): void {
    this.confirmWithdrawOpen.set(false);
    this.requestStatus.set('none');
    this.toast.info('Access request withdrawn.');
    this.requestWithdrawn.emit();
  }
}
