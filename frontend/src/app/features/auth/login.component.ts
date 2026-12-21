import { Component, inject, ChangeDetectionStrategy, signal, DestroyRef } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormGroup, FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink, ActivatedRoute } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AuthService } from '../../core/auth/auth.service';
import { LayoutComponent } from '../../shared/layout/layout.component';
import { UiToastService } from '../../shared/ui/toast.service';
import { extractErrorMessage } from '../../core/errors/api-error.model';

@Component({
  selector: 'app-login',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, LayoutComponent, DatePipe],
  templateUrl: './login.component.html',
})
export class LoginComponent {
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private readonly toast = inject(UiToastService);

  readonly form = new FormGroup({
    email: new FormControl('', { validators: [Validators.required, Validators.email], nonNullable: true }),
    password: new FormControl('', { validators: [Validators.required, Validators.minLength(6)], nonNullable: true }),
  });

  readonly showPassword = signal(false);
  readonly isLoading = signal(false);
  readonly errorMessage = signal('');
  readonly comingSoonMessage = signal('');
  readonly recoveryState = signal<{ token: string; scheduledPurgeAt?: string } | null>(null);
  readonly isRecovering = signal(false);

  showComingSoon(feature: string): void {
    const msg = `${feature} is coming soon.`;
    this.comingSoonMessage.set(msg);
    this.toast.info(msg);
  }

  onSubmit(): void {
    this.form.markAllAsTouched();
    if (this.form.invalid) return;

    this.isLoading.set(true);
    this.errorMessage.set('');
    this.comingSoonMessage.set('');

    const { email, password } = this.form.getRawValue();

    this.authService.login(email.trim(), password)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (response) => {
          this.isLoading.set(false);
          if (response.recoveryRequired && response.token) {
            this.recoveryState.set({
              token: response.token,
              scheduledPurgeAt: response.scheduledPurgeAt,
            });
            return;
          }
          const returnUrl = this.route.snapshot.queryParamMap.get('returnUrl') || '/events';
          this.router.navigateByUrl(returnUrl);
        },
        error: (err) => {
          this.isLoading.set(false);
          this.errorMessage.set(extractErrorMessage(err, 'Invalid email or password.'));
        },
      });
  }

  recoverAccount(): void {
    const recovery = this.recoveryState();
    if (!recovery) return;
    this.isRecovering.set(true);
    this.authService.recoverAccount(recovery.token)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.isRecovering.set(false);
          this.recoveryState.set(null);
          this.toast.success('Welcome back! Your account has been restored.');
          const returnUrl = this.route.snapshot.queryParamMap.get('returnUrl') || '/events';
          this.router.navigateByUrl(returnUrl);
        },
        error: (err) => {
          this.isRecovering.set(false);
          this.errorMessage.set(extractErrorMessage(err, 'Account recovery failed or recovery window expired.'));
          this.recoveryState.set(null);
        },
      });
  }

  dismissRecovery(): void {
    this.recoveryState.set(null);
  }
}
