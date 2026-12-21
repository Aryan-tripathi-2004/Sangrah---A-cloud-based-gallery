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
import { FormsModule } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { forkJoin, of } from 'rxjs';
import { catchError, map } from 'rxjs/operators';
import {
  EventCollaborator,
  EventParticipant,
} from '../../../core/api/models/api.models';
import { EventApiService } from '../../../core/api/services/event-api.service';
import { extractErrorMessage } from '../../../core/errors/api-error.model';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog/confirm-dialog.component';
import { UserAvatarComponent } from '../../../shared/components/user-avatar/user-avatar.component';
import { UiToastService } from '../../../shared/ui/toast.service';

export interface PeopleEntry extends EventCollaborator {
  role: 'OWNER' | 'COLLABORATOR' | 'GUEST';
  username?: string;
  showPermissions?: boolean;
}

@Component({
  selector: 'app-event-collaborators',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, UserAvatarComponent, ConfirmDialogComponent],
  templateUrl: './event-collaborators.component.html',
})
export class EventCollaboratorsComponent implements OnInit {
  readonly eventIdInput = input.required<string>({ alias: 'eventId' });
  readonly isOwner = input<boolean>(false);
  readonly peopleUpdated = output<void>();

  get eventId(): string {
    return this.eventIdInput();
  }

  private readonly api = inject(EventApiService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly currentTab = signal<'people' | 'add'>('people');
  readonly people = signal<PeopleEntry[]>([]);
  readonly loading = signal<boolean>(true);
  readonly isAdding = signal<boolean>(false);
  readonly busyUserId = signal<string | null>(null);

  readonly newCollaboratorEmail = signal<string>('');
  readonly newCollaboratorPermissions = {
    canUploadMedia: true,
    canDirectUpload: false,
    canReviewMedia: false,
    canReviewAccessRequests: false,
    canDeleteMedia: false,
    canEditEventDetails: false,
  };

  readonly pendingRemoveEntry = signal<PeopleEntry | null>(null);

  readonly ownerCount = computed(() => this.people().filter((p) => p.role === 'OWNER').length);
  readonly collaboratorCount = computed(() => this.people().filter((p) => p.role === 'COLLABORATOR').length);
  readonly guestCount = computed(() => this.people().filter((p) => p.role === 'GUEST').length);

  ngOnInit(): void {
    this.loadPeople();
  }

  loadPeople(): void {
    this.loading.set(true);
    forkJoin({
      participantsRaw: this.api.getEventParticipants(this.eventId, 0, 100).pipe(catchError(() => of([]))),
      collaboratorsRaw: this.api.getEventCollaborators(this.eventId).pipe(catchError(() => of([]))),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ participantsRaw, collaboratorsRaw }) => {
          const rawParticipants: EventParticipant[] = Array.isArray(participantsRaw)
            ? participantsRaw
            : (participantsRaw.participants ?? participantsRaw.content ?? []);
          const rawCollaborators: EventCollaborator[] = Array.isArray(collaboratorsRaw)
            ? collaboratorsRaw
            : (collaboratorsRaw as { collaborators?: EventCollaborator[] })?.collaborators || [];

          const collabById = new Map<string, EventCollaborator>(
            rawCollaborators.filter((c) => !!c?.userId).map((c) => [c.userId, c])
          );

          const merged: PeopleEntry[] = [];
          const seen = new Set<string>();

          for (const p of rawParticipants) {
            if (!p?.userId) continue;
            seen.add(p.userId);
            const roleUpper = (p.role || 'GUEST').toUpperCase();
            const normalizedRole: PeopleEntry['role'] =
              roleUpper === 'OWNER' ? 'OWNER' : roleUpper === 'COLLABORATOR' ? 'COLLABORATOR' : 'GUEST';
            const collab = collabById.get(p.userId);

            merged.push({
              userId: p.userId,
              displayName: p.displayName || collab?.displayName || p.email || p.username || 'Member',
              email: p.email || collab?.email,
              username: p.username,
              avatarUrl: p.avatarUrl || collab?.avatarUrl,
              role: normalizedRole,
              canUploadMedia: collab?.canUploadMedia ?? true,
              canDirectUpload: collab?.canDirectUpload ?? false,
              canReviewMedia: collab?.canReviewMedia ?? false,
              canReviewAccessRequests: collab?.canReviewAccessRequests ?? false,
              canDeleteMedia: collab?.canDeleteMedia ?? false,
              canEditEventDetails: collab?.canEditEventDetails ?? false,
              showPermissions: false,
            });
          }

          for (const c of rawCollaborators) {
            if (!c?.userId || seen.has(c.userId)) continue;
            merged.push({
              ...c,
              role: 'COLLABORATOR',
              displayName: c.displayName || c.email || 'Collaborator',
              showPermissions: false,
            });
          }

          // Order: Owner first, Collaborators, then Guests
          const rank: Record<PeopleEntry['role'], number> = { OWNER: 0, COLLABORATOR: 1, GUEST: 2 };
          merged.sort((a, b) => rank[a.role] - rank[b.role]);
          this.people.set(merged);
          this.loading.set(false);
        },
        error: () => {
          this.people.set([]);
          this.loading.set(false);
        },
      });
  }

  togglePermissions(person: PeopleEntry): void {
    if (person.role !== 'COLLABORATOR' || !this.isOwner()) return;
    this.people.update((list) =>
      list.map((p) => (p.userId === person.userId ? { ...p, showPermissions: !p.showPermissions } : p))
    );
  }

  updatePermissions(person: PeopleEntry): void {
    if (!this.isOwner() || person.role !== 'COLLABORATOR' || !person.userId) return;
    const payload = {
      permissions: {
        canUploadMedia: Boolean(person.canUploadMedia),
        canDirectUpload: Boolean(person.canDirectUpload),
        canReviewMedia: Boolean(person.canReviewMedia),
        canReviewAccessRequests: Boolean(person.canReviewAccessRequests),
        canDeleteMedia: Boolean(person.canDeleteMedia),
        canEditEventDetails: Boolean(person.canEditEventDetails),
      },
    };
    this.api
      .updateCollaboratorPermissions(this.eventId, person.userId, payload)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.toast.success('Collaborator permissions updated.');
          this.peopleUpdated.emit();
        },
        error: (err) => {
          this.toast.error(extractErrorMessage(err, 'Failed to update collaborator permissions.'));
          this.loadPeople();
        },
      });
  }

  promoteGuest(person: PeopleEntry): void {
    if (!this.isOwner() || person.role !== 'GUEST' || !person.userId) return;
    this.busyUserId.set(person.userId);
    this.api
      .promoteParticipant(this.eventId, person.userId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busyUserId.set(null);
          this.toast.success(`${person.displayName || 'Guest'} promoted to Collaborator.`);
          this.loadPeople();
          this.peopleUpdated.emit();
        },
        error: (err) => {
          this.busyUserId.set(null);
          this.toast.error(extractErrorMessage(err, 'Could not promote participant.'));
        },
      });
  }

  promptRemove(person: PeopleEntry): void {
    if (!this.isOwner() || person.role === 'OWNER') return;
    this.pendingRemoveEntry.set(person);
  }

  confirmRemove(): void {
    const entry = this.pendingRemoveEntry();
    if (!entry || !entry.userId) {
      this.pendingRemoveEntry.set(null);
      return;
    }
    this.pendingRemoveEntry.set(null);
    this.busyUserId.set(entry.userId);

    const request$ =
      entry.role === 'COLLABORATOR'
        ? this.api.removeEventCollaborator(this.eventId, entry.userId).pipe(map(() => void 0))
        : this.api.removeParticipant(this.eventId, entry.userId);

    request$.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.busyUserId.set(null);
        this.toast.success(`Removed ${entry.displayName || 'member'} from event.`);
        this.loadPeople();
        this.peopleUpdated.emit();
      },
      error: (err) => {
        this.busyUserId.set(null);
        this.toast.error(extractErrorMessage(err, 'Failed to remove member.'));
      },
    });
  }

  addCollaborator(): void {
    const email = this.newCollaboratorEmail().trim();
    if (!email || !email.includes('@')) {
      this.toast.warning('Please enter a valid user email address.');
      return;
    }

    this.isAdding.set(true);
    const payload = {
      userEmail: email,
      permissions: { ...this.newCollaboratorPermissions },
    };

    this.api
      .addEventCollaborator(this.eventId, payload)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.isAdding.set(false);
          this.newCollaboratorEmail.set('');
          this.currentTab.set('people');
          this.toast.success('Collaborator added to event.');
          this.loadPeople();
          this.peopleUpdated.emit();
        },
        error: (err) => {
          this.isAdding.set(false);
          this.toast.error(extractErrorMessage(err, 'Could not find a user with that email.'));
        },
      });
  }
}
