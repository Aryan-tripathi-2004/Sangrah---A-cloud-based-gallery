import { Component, ChangeDetectionStrategy, inject, signal, effect, PLATFORM_ID } from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { RouterOutlet } from '@angular/router';
import { AuthService } from './core/auth/auth.service';
import { UiToastContainerComponent } from './shared/ui/ui-toast-container.component';
import { OnboardingModalComponent } from './shared/ui/onboarding-modal.component';

@Component({
  selector: 'app-root',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, RouterOutlet, UiToastContainerComponent, OnboardingModalComponent],
  templateUrl: './app.html',
  styleUrl: './app.css',
})
export class App {
  private readonly authService = inject(AuthService);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  readonly onboardingOpen = signal<boolean>(false);

  constructor() {
    effect(() => {
      if (!this.isBrowser) return;
      const isAuth = this.authService.isAuthenticated();
      if (isAuth && this.authService.hasPendingOnboarding()) {
        this.onboardingOpen.set(true);
      } else if (!isAuth) {
        this.onboardingOpen.set(false);
      }
    });
  }

  onOnboardingCompleted(): void {
    this.onboardingOpen.set(false);
    this.authService.dismissOnboarding();
  }
}
