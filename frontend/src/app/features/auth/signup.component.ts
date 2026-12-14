import { Component, inject, ChangeDetectionStrategy, signal, computed, DestroyRef } from '@angular/core';
import { FormGroup, FormControl, ReactiveFormsModule, Validators, AbstractControl, ValidationErrors } from '@angular/forms';
import { Router, RouterLink, ActivatedRoute } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, of } from 'rxjs';
import { debounceTime, distinctUntilChanged, switchMap, catchError } from 'rxjs/operators';
import { AuthService } from '../../core/auth/auth.service';
import { UserApiService } from '../../core/api/services/user-api.service';
import { LayoutComponent } from '../../shared/layout/layout.component';
import { UiToastService } from '../../shared/ui/toast.service';
import { extractErrorMessage } from '../../core/errors/api-error.model';

@Component({
  selector: 'app-signup',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, LayoutComponent],
  templateUrl: './signup.component.html',
})
export class SignupComponent {
  private readonly authService = inject(AuthService);
  private readonly userApi = inject(UserApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private readonly toast = inject(UiToastService);

  private readonly usernameInput$ = new Subject<string>();

  readonly form = new FormGroup(
    {
      displayName: new FormControl('', { validators: [Validators.required, Validators.minLength(2)], nonNullable: true }),
      username: new FormControl('', {
        validators: [Validators.required, Validators.pattern(/^[a-zA-Z0-9._]{3,30}$/)],
        nonNullable: true,
      }),
      email: new FormControl('', { validators: [Validators.required, Validators.email], nonNullable: true }),
      password: new FormControl('', {
        validators: [Validators.required, Validators.minLength(8)],
        nonNullable: true,
      }),
      confirmPassword: new FormControl('', { validators: [Validators.required], nonNullable: true }),
    },
    { validators: this.passwordsMatchValidator }
  );

  readonly showPassword = signal(false);
  readonly isLoading = signal(false);
  readonly errorMessage = signal('');
  readonly comingSoonMessage = signal('');
  readonly usernameStatus = signal<'idle' | 'checking' | 'available' | 'taken'>('idle');
  readonly usernameFeedback = signal('');

  readonly passwordValue = signal('');
  readonly hasMinLength = computed(() => this.passwordValue().length >= 8);
  readonly hasMixedCase = computed(() => /[a-z]/.test(this.passwordValue()) && /[A-Z]/.test(this.passwordValue()));
  readonly hasNumberAndSpecial = computed(() => /[0-9]/.test(this.passwordValue()) && /[^A-Za-z0-9]/.test(this.passwordValue()));

  constructor() {
    this.form.controls.password.valueChanges
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((val) => this.passwordValue.set(val || ''));

    this.usernameInput$.pipe(
      debounceTime(350),
      distinctUntilChanged(),
      switchMap((raw) => {
        const clean = raw.trim().toLowerCase();
        if (!/^[a-z0-9._]{3,30}$/.test(clean)) {
          this.usernameStatus.set('idle');
          this.usernameFeedback.set('');
          return of(null);
        }
        this.usernameStatus.set('checking');
        return this.userApi.checkUsernameAvailability(clean).pipe(
          catchError(() => {
            this.usernameStatus.set('idle');
            return of(null);
          })
        );
      }),
      takeUntilDestroyed(this.destroyRef)
    ).subscribe((res) => {
      if (!res) return;
      if (res.available) {
        this.usernameStatus.set('available');
        this.usernameFeedback.set(`@${res.username} is available`);
      } else {
        this.usernameStatus.set('taken');
        this.usernameFeedback.set(res.reason || 'Username is already taken');
      }
    });
  }

  onUsernameInput(val: string): void {
    this.usernameInput$.next(val);
  }

  passwordsMatchValidator(control: AbstractControl): ValidationErrors | null {
    const password = control.get('password')?.value;
    const confirmPassword = control.get('confirmPassword')?.value;
    if (password && confirmPassword && password !== confirmPassword) {
      return { passwordMismatch: true };
    }
    return null;
  }

  showComingSoon(feature: string): void {
    const msg = `${feature} is coming soon.`;
    this.comingSoonMessage.set(msg);
    this.toast.info(msg);
  }

  onSubmit(): void {
    this.form.markAllAsTouched();
    if (this.form.invalid || this.usernameStatus() === 'taken') return;

    this.isLoading.set(true);
    this.errorMessage.set('');

    const { email, password, displayName, username } = this.form.getRawValue();

    this.authService.register(email.trim(), password, displayName.trim(), username.trim().toLowerCase())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          const returnUrl = this.route.snapshot.queryParamMap.get('returnUrl') || '/events';
          this.router.navigateByUrl(returnUrl);
        },
        error: (err) => {
          this.isLoading.set(false);
          this.errorMessage.set(extractErrorMessage(err, 'Signup failed. Please check your details.'));
        },
      });
  }
}
