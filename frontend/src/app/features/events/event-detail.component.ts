import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  PLATFORM_ID,
  computed,
  inject,
  signal,
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { of } from 'rxjs';
import { catchError, switchMap } from 'rxjs/operators';
import {
  Event,
  EventActivityItem,
  UpdateEventPayload,
} from '../../core/api/models/api.models';
import { EventApiService } from '../../core/api/services/event-api.service';
import { AuthService } from '../../core/auth/auth.service';
import { extractErrorMessage } from '../../core/errors/api-error.model';
import { PurgeWindowInfo, isNightlyPurgeWindowError } from '../../core/errors/purge-window.util';
import { ConfirmDialogComponent } from '../../shared/components/confirm-dialog/confirm-dialog.component';
import { LayoutComponent } from '../../shared/layout/layout.component';
import { PurgeWindowNoticeDialogComponent } from '../../shared/ui/purge-window-notice-dialog.component';
import { QrCodeModalComponent } from '../../shared/ui/qr-code-modal.component';
import { ShareModalComponent } from '../../shared/ui/share-modal.component';
import { UiToastService } from '../../shared/ui/toast.service';
import { UiEmptyStateComponent } from '../../shared/ui/ui-empty-state.component';
import { UploadModalComponent } from '../../shared/ui/upload-modal.component';
import { EventAccessRequestComponent } from './components/event-access-request.component';
import { EventAccessRequestsComponent } from './components/event-access-requests.component';
import { EventActivityTimelineComponent } from './components/event-activity-timeline.component';
import { EventCollaboratorsComponent } from './components/event-collaborators.component';
import { EventMediaApprovalComponent } from './components/event-media-approval.component';
import { EventTimelineComponent } from './components/event-timeline.component';
import {
  DEFAULT_EVENT_PERMISSIONS,
  EventPermissions,
  EventPermissionsService,
} from './event-permissions.service';
import { EventService } from './event.service';

export type EventWorkspaceTab = 'media' | 'people' | 'requests' | 'activity';
export type EventSettingsTab = 'general' | 'collaborators' | 'share' | 'details';

@Component({
  selector: 'app-event-detail',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    FormsModule,
    RouterLink,
    LayoutComponent,
    EventTimelineComponent,
    EventActivityTimelineComponent,
    EventCollaboratorsComponent,
    EventMediaApprovalComponent,
    EventAccessRequestsComponent,
    EventAccessRequestComponent,
    UploadModalComponent,
    ShareModalComponent,
    QrCodeModalComponent,
    ConfirmDialogComponent,
    PurgeWindowNoticeDialogComponent,
    UiEmptyStateComponent,
  ],
  templateUrl: './event-detail.component.html',
})
export class EventDetailComponent implements OnInit {
  private readonly api = inject(EventApiService);
  private readonly eventService = inject(EventService);
  private readonly permissionsService = inject(EventPermissionsService);
  private readonly authService = inject(AuthService);
  private readonly toast = inject(UiToastService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  readonly eventId = signal<string>('');
  readonly event = signal<Event | null>(null);
  readonly isLoading = signal<boolean>(true);
  readonly requiresApproval = signal<boolean>(false);
  readonly errorState = signal<'none' | 'private-denied' | 'not-found' | 'error'>('none');
  readonly errorMessage = signal<string>('');

  readonly permissions = signal<EventPermissions>(DEFAULT_EVENT_PERMISSIONS);
  readonly isEventOwner = computed(() => this.permissions().isEventOwner);
  readonly isCollaborator = computed(() => this.permissions().isCollaborator);
  readonly canUploadMedia = computed(() => this.permissions().canUploadMedia);
  readonly canDirectUpload = computed(() => this.permissions().canDirectUpload);
  readonly canDeleteMedia = computed(() => this.permissions().canDeleteMedia);
  readonly canReviewMedia = computed(() => this.permissions().canReviewMedia);
  readonly canReviewAccessRequests = computed(() => this.permissions().canReviewAccessRequests);
  readonly canEditEventDetails = computed(() => this.permissions().canEditEventDetails);

  readonly settingsMode = signal<boolean>(false);
  readonly currentTab = signal<EventWorkspaceTab>('media');
  readonly pendingSubTab = signal<'media' | 'access'>('media');
  readonly settingsTab = signal<EventSettingsTab>('general');

  readonly uploadModalOpen = signal<boolean>(false);
  readonly shareModalOpen = signal<boolean>(false);
  readonly qrModalOpen = signal<boolean>(false);
  readonly confirmDeleteOpen = signal<boolean>(false);
  readonly confirmPermanentDeleteOpen = signal<boolean>(false);
  readonly purgeNotice = signal<PurgeWindowInfo | null>(null);

  // Activity tab state
  readonly activities = signal<EventActivityItem[]>([]);
  readonly activityLoading = signal<boolean>(false);
  readonly activityForbidden = signal<boolean>(false);

  // Event settings form state
  readonly editTitle = signal<string>('');
  readonly editDescription = signal<string>('');
  readonly editDate = signal<string>('');
  readonly editVisibility = signal<'PUBLIC' | 'PROTECTED' | 'PRIVATE'>('PROTECTED');
  readonly editModerationEnabled = signal<boolean>(true);
  readonly editActivityVisibility = signal<'OWNER_ONLY' | 'OWNER_AND_COLLABORATORS' | 'EVERYONE_WITH_ACCESS'>('OWNER_AND_COLLABORATORS');
  readonly editCoverFile = signal<File | null>(null);
  readonly editCoverPreview = signal<string | null>(null);
  readonly coverLoadError = signal<boolean>(false);
  readonly savingSettings = signal<boolean>(false);
  readonly deletingEvent = signal<boolean>(false);

  readonly pendingAccessCount = signal<number>(0);
  readonly pendingMediaCount = this.eventService.pendingCount;
  readonly approvedMediaCount = this.eventService.approvedCount;
  readonly totalPendingBadge = computed(() => this.pendingAccessCount() + this.pendingMediaCount());
  readonly collaboratorCount = computed(() => this.event()?.collaborators?.length ?? 0);

  readonly canUploadToEvent = computed(() =>
    this.permissionsService.canUploadMediaToEvent(this.event(), this.permissions(), this.requiresApproval())
  );

  readonly canManageSettings = computed(() => this.isEventOwner() || this.canEditEventDetails());
  readonly canSeeRequestsTab = computed(
    () => this.isEventOwner() || this.canReviewMedia() || this.canReviewAccessRequests()
  );

  readonly shareUrl = computed(() => {
    const id = this.eventId();
    if (this.isBrowser) {
      return `${window.location.origin}/events/${id}`;
    }
    return `/events/${id}`;
  });

  ngOnInit(): void {
    this.route.paramMap
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((params) => {
        const id = params.get('id') || '';
        if (!id) return;
        this.eventId.set(id);
        const querySettings = this.route.snapshot.queryParamMap.get('settings') === 'true';
        const queryTab = this.route.snapshot.queryParamMap.get('tab') as EventWorkspaceTab | null;
        if (querySettings) {
          this.settingsMode.set(true);
        } else if (queryTab && ['media', 'people', 'requests', 'activity'].includes(queryTab)) {
          this.currentTab.set(queryTab);
        }
        this.loadEvent(id);
      });
  }

  getCoverUrl(mediaId?: string): string | null {
    if (!mediaId) return null;
    return this.api.getMediaFileUrl(mediaId);
  }

  loadEvent(id = this.eventId()): void {
    if (!id) return;
    this.isLoading.set(true);
    this.coverLoadError.set(false);
    this.errorState.set('none');
    this.errorMessage.set('');

    this.api
      .getEventById(id)
      .pipe(
        switchMap((ev: Event) =>
          this.authService.getCurrentUserId().pipe(
            catchError(() => of('')),
            switchMap((uid: string) => {
              const normalized: Event = {
                ...ev,
                id: ev.id || ev.eventId || id,
                visibility: (ev.visibility || 'PUBLIC').toUpperCase(),
              };
              const perms = uid ? this.permissionsService.computePermissions(normalized, uid) : DEFAULT_EVENT_PERMISSIONS;
              this.permissions.set(perms);

              if (normalized.visibility === 'PRIVATE' && !perms.isEventOwner && !perms.isCollaborator) {
                this.event.set(null);
                this.errorState.set('private-denied');
                return of([]);
              }

              this.event.set(normalized);
              this.requiresApproval.set(
                normalized.requiresApproval === true && !perms.isEventOwner && !perms.isCollaborator
              );
              this.pendingAccessCount.set(normalized.pendingRequestsCount ?? 0);
              this.syncSettingsForm(normalized);

              if (!this.requiresApproval()) {
                return this.eventService.loadEventMedia(normalized.id, 0, 50, false, 'timeline').pipe(
                  catchError(() => of([]))
                );
              }
              return of([]);
            })
          )
        ),
        takeUntilDestroyed(this.destroyRef)
      )
      .subscribe({
        next: () => {
          this.isLoading.set(false);
          if (this.currentTab() === 'activity' && !this.requiresApproval() && this.errorState() === 'none') {
            this.loadActivity();
          }
        },
        error: (err) => {
          this.isLoading.set(false);
          if (err?.status === 403) {
            this.errorState.set('private-denied');
          } else if (err?.status === 404) {
            this.errorState.set('not-found');
          } else {
            this.errorState.set('error');
            this.errorMessage.set(extractErrorMessage(err, 'Unable to load event details.'));
          }
        },
      });
  }

  private syncSettingsForm(ev: Event): void {
    this.editTitle.set(ev.title || '');
    this.editDescription.set(ev.description || '');
    this.editDate.set(ev.eventDate ? String(ev.eventDate).slice(0, 10) : '');
    const vis = (ev.visibility || 'PROTECTED').toUpperCase();
    this.editVisibility.set(vis === 'PUBLIC' || vis === 'PRIVATE' ? vis : 'PROTECTED');
    this.editModerationEnabled.set(Boolean(ev.moderationEnabled));
    const act = (ev.activityVisibility || 'OWNER_AND_COLLABORATORS').toUpperCase();
    this.editActivityVisibility.set(
      act === 'OWNER_ONLY' || act === 'EVERYONE_WITH_ACCESS' ? act : 'OWNER_AND_COLLABORATORS'
    );
  }

  switchTab(tab: EventWorkspaceTab): void {
    this.settingsMode.set(false);
    this.currentTab.set(tab);
    if (tab === 'activity') {
      this.loadActivity();
    } else if (tab === 'media' && this.eventService.currentMediaView() !== 'timeline') {
      this.eventService.loadEventMedia(this.eventId(), 0, 50, false, 'timeline').subscribe();
    }
  }

  openSettings(tab: EventSettingsTab = 'general'): void {
    if (!this.canManageSettings()) return;
    const ev = this.event();
    if (ev) this.syncSettingsForm(ev);
    this.settingsTab.set(tab);
    this.settingsMode.set(true);
  }

  closeSettings(): void {
    this.settingsMode.set(false);
  }

  navigateToEvents(): void {
    this.router.navigate(['/events']);
  }

  loadActivity(): void {
    const id = this.eventId();
    if (!id) return;
    this.activityLoading.set(true);
    this.activityForbidden.set(false);

    this.api
      .getEventActivity(id, 0, 40)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => {
          const list = Array.isArray(res) ? res : (res.content ?? []);
          this.activities.set(list);
          this.activityLoading.set(false);
        },
        error: (err) => {
          this.activityLoading.set(false);
          if (err?.status === 403) {
            this.activityForbidden.set(true);
            this.activities.set([]);
          } else {
            this.toast.error(extractErrorMessage(err, 'Unable to load event activity.'));
          }
        },
      });
  }

  onCoverSelected(ev: globalThis.Event): void {
    const input = ev.target as HTMLInputElement;
    if (!input.files || input.files.length === 0) return;
    const file = input.files[0];
    if (!file.type.startsWith('image/')) {
      this.toast.warning('Please select an image file for the cover photo.');
      return;
    }
    this.editCoverFile.set(file);
    if (this.isBrowser) {
      const prev = this.editCoverPreview();
      if (prev) URL.revokeObjectURL(prev);
      this.editCoverPreview.set(URL.createObjectURL(file));
    }
  }

  saveSettings(): void {
    const id = this.eventId();
    const title = this.editTitle().trim();
    if (!id || !title) {
      this.toast.warning('Event name cannot be empty.');
      return;
    }

    this.savingSettings.set(true);
    const desc = this.editDescription().trim();
    const dateVal = this.editDate().trim();

    const payload: UpdateEventPayload = {
      title,
      description: desc ? desc : null,
      eventDate: dateVal ? dateVal : null,
      visibility: this.editVisibility(),
      moderationEnabled: this.editModerationEnabled(),
      activityVisibility: this.editActivityVisibility(),
    };

    this.api
      .updateEvent(id, payload, this.editCoverFile() || undefined)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.savingSettings.set(false);
          this.editCoverFile.set(null);
          this.toast.success('Event settings saved.');
          this.loadEvent(id);
        },
        error: (err) => {
          this.savingSettings.set(false);
          this.toast.error(extractErrorMessage(err, 'Failed to update event settings.'));
        },
      });
  }

  copyShareUrl(): void {
    if (!this.isBrowser || !navigator.clipboard) return;
    navigator.clipboard
      .writeText(this.shareUrl())
      .then(() => this.toast.success('Event link copied to clipboard.'))
      .catch(() => this.toast.error('Could not copy link automatically.'));
  }

  onUploadFinished(): void {
    this.loadEvent(this.eventId());
  }

  onRequestsUpdated(): void {
    this.loadEvent(this.eventId());
  }

  confirmSoftDelete(): void {
    const id = this.eventId();
    if (!id) return;
    this.confirmDeleteOpen.set(false);
    this.deletingEvent.set(true);

    this.api
      .deleteEvent(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.deletingEvent.set(false);
          this.toast.success('Moved to Deleted Events. Recoverable before 11:55 PM IST.');
          this.router.navigate(['/events']);
        },
        error: (err) => {
          this.deletingEvent.set(false);
          const purge = isNightlyPurgeWindowError(err);
          if (purge) {
            this.purgeNotice.set(purge);
            return;
          }
          this.toast.error(extractErrorMessage(err, 'Failed to delete event.'));
        },
      });
  }

  confirmPermanentDelete(): void {
    const id = this.eventId();
    if (!id) return;
    this.confirmPermanentDeleteOpen.set(false);
    this.purgeNotice.set(null);
    this.deletingEvent.set(true);

    this.api
      .permanentlyDeleteEvent(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.deletingEvent.set(false);
          this.toast.success('Event permanently deleted.');
          this.router.navigate(['/events']);
        },
        error: (err) => {
          this.deletingEvent.set(false);
          this.toast.error(extractErrorMessage(err, 'Failed to permanently delete event.'));
        },
      });
  }

  restoreDeletedEvent(): void {
    const id = this.eventId();
    if (!id) return;
    this.api
      .restoreEvent(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.toast.success('Event restored along with intact media.');
          this.loadEvent(id);
        },
        error: (err) => {
          const purge = isNightlyPurgeWindowError(err);
          if (purge) {
            this.purgeNotice.set(purge);
            return;
          }
          this.toast.error(extractErrorMessage(err, 'Failed to restore event.'));
        },
      });
  }
}
