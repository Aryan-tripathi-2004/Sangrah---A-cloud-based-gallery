import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  inject,
  signal,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import {
  FormControl,
  FormGroup,
  FormsModule,
  ReactiveFormsModule,
  Validators,
} from '@angular/forms';
import { RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, forkJoin, of } from 'rxjs';
import { catchError, debounceTime, distinctUntilChanged, filter, switchMap } from 'rxjs/operators';
import { User } from '../../core/api/models/api.models';
import { NotificationApiService } from '../../core/api/services/notification-api.service';
import { UserApiService } from '../../core/api/services/user-api.service';
import { AuthService } from '../../core/auth/auth.service';
import { extractErrorMessage } from '../../core/errors/api-error.model';
import { PurgeWindowInfo, isNightlyPurgeWindowError } from '../../core/errors/purge-window.util';
import { ConfirmDialogComponent } from '../../shared/components/confirm-dialog/confirm-dialog.component';
import { UserAvatarComponent } from '../../shared/components/user-avatar/user-avatar.component';
import { LayoutComponent } from '../../shared/layout/layout.component';
import { PurgeWindowNoticeDialogComponent } from '../../shared/ui/purge-window-notice-dialog.component';
import { UiToastService } from '../../shared/ui/toast.service';
import {
  USERNAME_MAX_LENGTH,
  USERNAME_MIN_LENGTH,
  USERNAME_PATTERN,
  USERNAME_RULE_HINT,
  isValidUsernameFormat,
} from '../../shared/utils/username.utils';

@Component({
  selector: 'app-settings',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    ReactiveFormsModule,
    FormsModule,
    RouterLink,
    LayoutComponent,
    UserAvatarComponent,
    ConfirmDialogComponent,
    PurgeWindowNoticeDialogComponent,
  ],
  templateUrl: './settings.component.html',
})
export class SettingsComponent implements OnInit {
  private readonly userApi = inject(UserApiService);
  private readonly notificationApi = inject(NotificationApiService);
  private readonly authService = inject(AuthService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly user = signal<User | null>(null);
  readonly loadError = signal<string | null>(null);
  readonly savingProfile = signal<boolean>(false);
  readonly changingPassword = signal<boolean>(false);
  readonly savingPreferences = signal<boolean>(false);

  // Username availability state
  readonly usernameStatus = signal<'idle' | 'checking' | 'available' | 'taken' | 'invalid'>('idle');
  private readonly usernameCheck$ = new Subject<string>();
  private originalUsername = '';

  // Password visibility
  readonly showCurrentPwd = signal(false);
  readonly showNewPwd = signal(false);
  readonly passwordError = signal('');

  // Notification preferences
  readonly inAppEnabled = signal<boolean>(true);
  readonly emailEnabled = signal<boolean>(true);

  // Account deletion state
  readonly softDeleteDialogOpen = signal<boolean>(false);
  readonly permanentDeleteDialogOpen = signal<boolean>(false);
  readonly permanentConfirmEmail = signal<string>('');
  readonly isDeleting = signal<boolean>(false);
  readonly purgeNotice = signal<PurgeWindowInfo | null>(null);

  readonly usernameRuleHint = USERNAME_RULE_HINT;

  readonly accountForm = new FormGroup({
    email: new FormControl({ value: '', disabled: true }, { nonNullable: true }),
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
    bio: new FormControl('', { validators: [Validators.maxLength(240)], nonNullable: true }),
    isProfilePublic: new FormControl(false, { nonNullable: true }),
  });

  readonly passwordForm = new FormGroup({
    currentPassword: new FormControl('', { validators: [Validators.required], nonNullable: true }),
    newPassword: new FormControl('', {
      validators: [
        Validators.required,
        Validators.minLength(8),
        Validators.pattern(/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d)(?=.*[^a-zA-Z0-9]).{8,}$/),
      ],
      nonNullable: true,
    }),
    confirmPassword: new FormControl('', { validators: [Validators.required], nonNullable: true }),
  });

  constructor() {
    this.usernameCheck$
      .pipe(
        debounceTime(350),
        distinctUntilChanged(),
        filter((val) => val.trim().toLowerCase() !== this.originalUsername.toLowerCase()),
        switchMap((val) => {
          const clean = val.trim().toLowerCase();
          if (!isValidUsernameFormat(clean)) {
            this.usernameStatus.set('invalid');
            return of(null);
          }
          this.usernameStatus.set('checking');
          return this.userApi.checkUsernameAvailability(clean).pipe(catchError(() => of(null)));
        }),
        takeUntilDestroyed(this.destroyRef)
      )
      .subscribe((res) => {
        if (!res) return;
        this.usernameStatus.set(res.available ? 'available' : 'taken');
      });
  }

  ngOnInit(): void {
    this.loadSettings();
  }

  loadSettings(): void {
    this.loadError.set(null);
    let profileError: string | null = null;
    forkJoin({
      profile: this.userApi.getProfile().pipe(
        catchError((err: { error?: { message?: string }; message?: string }) => {
          profileError = err?.error?.message || err?.message || 'Unable to load account settings.';
          return of(null);
        })
      ),
      prefs: this.notificationApi.getPreferences().pipe(catchError(() => of(null))),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(({ profile, prefs }) => {
        if (profile) {
          this.user.set(profile);
          this.originalUsername = profile.username || '';
          this.accountForm.patchValue({
            email: profile.email,
            displayName: profile.displayName || '',
            username: profile.username || '',
            bio: profile.bio || '',
            isProfilePublic: Boolean(profile.isProfilePublic),
          });
        } else {
          const message = profileError || 'Unable to load account settings.';
          this.loadError.set(message);
          this.toast.error(message);
        }
        if (prefs) {
          this.inAppEnabled.set(prefs.inAppEnabled);
          this.emailEnabled.set(prefs.emailEnabled);
        }
      });
  }

  onUsernameChanged(value: string): void {
    const clean = (value || '').trim().toLowerCase();
    if (clean === this.originalUsername.toLowerCase()) {
      this.usernameStatus.set('idle');
      return;
    }
    this.usernameCheck$.next(clean);
  }

  saveAccountSettings(): void {
    if (this.accountForm.invalid || this.usernameStatus() === 'taken' || this.usernameStatus() === 'invalid') {
      this.accountForm.markAllAsTouched();
      return;
    }

    this.savingProfile.set(true);
    const val = this.accountForm.getRawValue();
    this.userApi
      .updateProfile({
        displayName: val.displayName.trim(),
        username: val.username.trim().toLowerCase(),
        bio: val.bio.trim(),
        isProfilePublic: val.isProfilePublic,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (updated) => {
          this.user.set(updated);
          this.originalUsername = updated.username || '';
          this.usernameStatus.set('idle');
          this.savingProfile.set(false);
          this.toast.success('Account details saved.');
        },
        error: (err) => {
          this.savingProfile.set(false);
          this.toast.error(extractErrorMessage(err, 'Failed to save account details.'));
        },
      });
  }

  onChangePassword(): void {
    this.passwordError.set('');
    if (this.passwordForm.invalid) {
      this.passwordForm.markAllAsTouched();
      this.passwordError.set(
        'Password must be 8+ characters with uppercase, lowercase, a number, and a special character.'
      );
      return;
    }

    const { currentPassword, newPassword, confirmPassword } = this.passwordForm.getRawValue();
    if (newPassword !== confirmPassword) {
      this.passwordError.set('New password and confirmation do not match.');
      return;
    }

    this.changingPassword.set(true);
    this.userApi
      .changePassword({ currentPassword, newPassword })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.changingPassword.set(false);
          this.passwordForm.reset();
          this.toast.success('Password updated successfully.');
        },
        error: (err) => {
          this.changingPassword.set(false);
          const msg = extractErrorMessage(err, 'Could not update password.');
          this.passwordError.set(msg);
          this.toast.error(msg);
        },
      });
  }

  togglePreference(kind: 'inApp' | 'email', enabled: boolean): void {
    if (kind === 'inApp') this.inAppEnabled.set(enabled);
    else this.emailEnabled.set(enabled);

    this.savingPreferences.set(true);
    this.notificationApi
      .updatePreferences({
        inAppEnabled: this.inAppEnabled(),
        emailEnabled: this.emailEnabled(),
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (saved) => {
          this.inAppEnabled.set(saved.inAppEnabled);
          this.emailEnabled.set(saved.emailEnabled);
          this.savingPreferences.set(false);
          this.toast.success('Notification preferences updated.');
        },
        error: (err) => {
          this.savingPreferences.set(false);
          this.toast.error(extractErrorMessage(err, 'Failed to update preferences.'));
        },
      });
  }

  executeSoftDeleteAccount(): void {
    this.softDeleteDialogOpen.set(false);
    this.isDeleting.set(true);

    this.userApi
      .deleteAccount(false)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.isDeleting.set(false);
          this.toast.info('Account scheduled for deletion at 11:55 PM IST. Sign back in beforehand to recover.');
          this.authService.logout();
        },
        error: (err) => {
          this.isDeleting.set(false);
          const purge = isNightlyPurgeWindowError(err);
          if (purge) {
            this.purgeNotice.set(purge);
            return;
          }
          this.toast.error(extractErrorMessage(err, 'Could not schedule account deletion.'));
        },
      });
  }

  openPermanentDelete(): void {
    this.purgeNotice.set(null);
    this.permanentConfirmEmail.set('');
    this.permanentDeleteDialogOpen.set(true);
  }

  executePermanentDeleteAccount(): void {
    const email = this.user()?.email || '';
    if (!email || this.permanentConfirmEmail().trim() !== email) {
      this.toast.warning('Please enter your exact account email to confirm.');
      return;
    }

    this.isDeleting.set(true);
    this.userApi
      .deleteAccount(true)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.isDeleting.set(false);
          this.permanentDeleteDialogOpen.set(false);
          this.toast.success('Account permanently deleted.');
          this.authService.logout();
        },
        error: (err) => {
          this.isDeleting.set(false);
          this.toast.error(extractErrorMessage(err, 'Failed to permanently delete account.'));
        },
      });
  }
}
