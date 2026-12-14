import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  OnDestroy,
  PLATFORM_ID,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, of } from 'rxjs';
import { catchError, debounceTime, distinctUntilChanged, filter, switchMap } from 'rxjs/operators';
import { User } from '../../../../core/api/models/api.models';
import { UserApiService } from '../../../../core/api/services/user-api.service';
import { extractErrorMessage } from '../../../../core/errors/api-error.model';
import {
  closeNativeDialog,
  installDialogClosedByFallback,
  syncModalDialogState,
} from '../../../billing/utils/billing-format.utils';
import {
  USERNAME_MAX_LENGTH,
  USERNAME_MIN_LENGTH,
  USERNAME_PATTERN,
  USERNAME_RULE_HINT,
  isValidUsernameFormat,
} from '../../../../shared/utils/username.utils';
import { UiToastService } from '../../../../shared/ui/toast.service';

@Component({
  selector: 'app-edit-profile-modal',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, ReactiveFormsModule, RouterLink],
  templateUrl: './edit-profile-modal.component.html',
})
export class EditProfileModalComponent implements OnDestroy {
  private readonly userApi = inject(UserApiService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  readonly open = input<boolean>(false);
  readonly user = input<User | null>(null);

  readonly closed = output<void>();
  readonly profileUpdated = output<User>();

  readonly dialogEl = viewChild<ElementRef<HTMLDialogElement>>('dialogEl');
  readonly displayNameInput = viewChild<ElementRef<HTMLInputElement>>('displayNameInput');
  readonly usernameInput = viewChild<ElementRef<HTMLInputElement>>('usernameInput');

  readonly saving = signal<boolean>(false);
  readonly submitted = signal<boolean>(false);
  readonly serverError = signal<string | null>(null);
  readonly usernameStatus = signal<'idle' | 'checking' | 'available' | 'taken' | 'invalid'>('idle');

  readonly usernameRuleHint = USERNAME_RULE_HINT;
  readonly usernameMaxLength = USERNAME_MAX_LENGTH;

  private readonly usernameCheck$ = new Subject<string>();
  private originalUsername = '';
  private cleanupFallback: (() => void) | null = null;

  readonly form = new FormGroup({
    displayName: new FormControl('', {
      validators: [Validators.required, Validators.maxLength(50)],
      nonNullable: true,
    }),
    username: new FormControl('', {
      validators: [
        Validators.required,
        Validators.minLength(USERNAME_MIN_LENGTH),
        Validators.maxLength(USERNAME_MAX_LENGTH),
        Validators.pattern(USERNAME_PATTERN),
      ],
      nonNullable: true,
    }),
    bio: new FormControl('', {
      validators: [Validators.maxLength(240)],
      nonNullable: true,
    }),
    isProfilePublic: new FormControl(false, { nonNullable: true }),
  });

  readonly bioLength = signal<number>(0);

  readonly usernamePreviewHandle = computed(() => {
    const u = this.user();
    return u?.username || 'username';
  });

  constructor() {
    this.form.controls.bio.valueChanges
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((val) => this.bioLength.set((val ?? '').length));

    this.usernameCheck$
      .pipe(
        debounceTime(350),
        distinctUntilChanged(),
        filter((val) => val.trim().toLowerCase() !== this.originalUsername.toLowerCase()),
        switchMap((val) => {
          const trimmed = val.trim();
          if (!isValidUsernameFormat(trimmed)) {
            this.usernameStatus.set('invalid');
            return of(null);
          }
          this.usernameStatus.set('checking');
          return this.userApi.checkUsernameAvailability(trimmed.toLowerCase()).pipe(catchError(() => of(null)));
        }),
        takeUntilDestroyed(this.destroyRef)
      )
      .subscribe((res) => {
        if (!res) return;
        this.usernameStatus.set(res.available ? 'available' : 'taken');
      });

    effect(() => {
      const shouldOpen = this.open();
      const u = this.user();
      if (shouldOpen && u) {
        this.resetFormFromUser(u);
      }
      if (!this.isBrowser) return;
      queueMicrotask(() => {
        const dialog = this.dialogEl()?.nativeElement;
        if (!dialog) return;
        if (!this.cleanupFallback) {
          this.cleanupFallback = installDialogClosedByFallback(dialog);
        }
        syncModalDialogState(dialog, shouldOpen);
      });
    });
  }

  private resetFormFromUser(u: User): void {
    this.originalUsername = u.username || '';
    const bioVal = u.bio || '';
    this.form.reset({
      displayName: u.displayName || '',
      username: u.username || '',
      bio: bioVal,
      isProfilePublic: Boolean(u.isProfilePublic),
    });
    this.bioLength.set(bioVal.length);
    this.usernameStatus.set('idle');
    this.submitted.set(false);
    this.serverError.set(null);
  }

  onUsernameInput(value: string): void {
    this.serverError.set(null);
    const clean = (value || '').trim().toLowerCase();
    if (!clean || clean === this.originalUsername.toLowerCase()) {
      this.usernameStatus.set('idle');
      return;
    }
    this.usernameCheck$.next(clean);
  }

  hasDisplayNameError(): boolean {
    const ctrl = this.form.controls.displayName;
    return (ctrl.touched || this.submitted()) && (ctrl.invalid || !ctrl.value.trim());
  }

  hasUsernameError(): boolean {
    const ctrl = this.form.controls.username;
    const status = this.usernameStatus();
    if (status === 'taken' || status === 'invalid') {
      return ctrl.touched || this.submitted();
    }
    return (ctrl.touched || this.submitted()) && (ctrl.invalid || !isValidUsernameFormat(ctrl.value));
  }

  usernameDescribedBy(): string {
    return this.hasUsernameError() ? 'ep-username-hint ep-username-error' : 'ep-username-hint';
  }

  onSubmit(): void {
    this.submitted.set(true);
    this.serverError.set(null);
    this.form.markAllAsTouched();

    const raw = this.form.getRawValue();
    const cleanDisplayName = raw.displayName.trim();
    const cleanUsername = raw.username.trim().toLowerCase();

    if (!cleanDisplayName || this.form.controls.displayName.invalid) {
      this.displayNameInput()?.nativeElement.focus();
      return;
    }

    if (
      this.form.controls.username.invalid ||
      !isValidUsernameFormat(cleanUsername) ||
      this.usernameStatus() === 'taken' ||
      this.usernameStatus() === 'invalid' ||
      this.usernameStatus() === 'checking'
    ) {
      this.usernameInput()?.nativeElement.focus();
      return;
    }

    if (this.form.invalid || this.saving()) {
      return;
    }

    this.saving.set(true);
    this.userApi
      .updateProfile({
        displayName: cleanDisplayName,
        username: cleanUsername,
        bio: raw.bio.trim(),
        isProfilePublic: raw.isProfilePublic,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (updated) => {
          this.saving.set(false);
          this.toast.success('Profile updated.');
          this.profileUpdated.emit(updated);
          this.closeModal();
        },
        error: (err) => {
          this.saving.set(false);
          const msg = extractErrorMessage(err, 'Failed to update profile.');
          this.serverError.set(msg);
          this.toast.error(msg);
        },
      });
  }

  closeModal(): void {
    const dialog = this.dialogEl()?.nativeElement;
    if (dialog?.open) {
      closeNativeDialog(dialog);
    } else {
      this.closed.emit();
    }
  }

  onDialogClose(): void {
    const dialog = this.dialogEl()?.nativeElement;
    if (dialog) {
      dialog.returnValue = '';
    }
    this.closed.emit();
  }

  ngOnDestroy(): void {
    this.cleanupFallback?.();
  }
}
