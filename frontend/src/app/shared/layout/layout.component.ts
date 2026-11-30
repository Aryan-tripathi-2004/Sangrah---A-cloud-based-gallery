import { Component, inject, viewChild, input, ChangeDetectionStrategy, signal, computed, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { NotificationPanelComponent } from '../components/notification-panel.component';
import { NotificationService } from '../../core/notifications/notification.service';
import { NavbarMobileMenuComponent, NavbarLink } from './navbar-mobile-menu/navbar-mobile-menu.component';
import { NavbarUserControlsComponent } from './navbar-user-controls/navbar-user-controls.component';
import { AppFooterComponent } from './app-footer/app-footer.component';

@Component({
  selector: 'app-layout',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    RouterLink,
    RouterLinkActive,
    NotificationPanelComponent,
    NavbarMobileMenuComponent,
    NavbarUserControlsComponent,
    AppFooterComponent,
  ],
  templateUrl: './layout.component.html',
})
export class LayoutComponent implements OnInit {
  private readonly authService = inject(AuthService);
  private readonly notificationService = inject(NotificationService);

  readonly variant = input<'default' | 'billing'>('default');
  readonly showFooter = input<boolean | undefined>(undefined);
  readonly shouldShowFooter = computed(() => this.showFooter() ?? this.variant() !== 'billing');
  readonly notificationPanel = viewChild(NotificationPanelComponent);

  readonly isAuthenticated$ = this.authService.isAuthenticated$;
  readonly isAuthenticated = this.authService.isAuthenticated;
  readonly currentUser = this.authService.currentUser;
  readonly unreadCount = this.notificationService.unreadCount;
  readonly showNotifications = signal<boolean>(false);
  readonly mobileMenuOpen = signal<boolean>(false);

  private readonly publicNavLinks: readonly NavbarLink[] = [
    { label: 'Login', route: '/login', exact: true },
    { label: 'Sign Up', route: '/signup', exact: true },
  ];

  private readonly authNavLinks: readonly NavbarLink[] = [
    { label: 'Dashboard', route: '/dashboard', exact: true },
    { label: 'Events', route: '/event', exact: false },
    { label: 'Gallery', route: '/gallery', exact: false },
    { label: 'Billing', route: '/billing', exact: false },
    { label: 'Requests', route: '/pending-requests', exact: false },
    { label: 'About', route: '/about', exact: false },
  ];

  readonly activeNavLinks = computed(() =>
    this.isAuthenticated() ? this.authNavLinks : this.publicNavLinks
  );

  readonly profileAriaLabel = computed(() => {
    const user = this.currentUser();
    return user?.displayName ? `${user.displayName} profile` : 'User Profile';
  });

  readonly navLinkClassesFn = (isActive: boolean, mobile = false): string =>
    this.navLinkClasses(isActive, mobile);

  /**
   * Computes mutually exclusive nav link classes so Tailwind CSS v4 color utilities
   * never override `text-white` with `text-zinc-600` on active routes.
   */
  navLinkClasses(isActive: boolean, mobile = false): string {
    const base = mobile
      ? 'block px-3 py-2 rounded-md text-sm font-medium transition'
      : 'px-3.5 py-1.5 rounded-md text-sm font-medium transition whitespace-nowrap';

    if (this.variant() === 'billing') {
      if (isActive) {
        return mobile
          ? `${base} bg-zinc-900 text-white`
          : `${base} bg-zinc-900 text-white shadow-xs`;
      }
      return mobile
        ? `${base} text-zinc-700 hover:text-zinc-900 hover:bg-zinc-100`
        : `${base} text-zinc-600 hover:text-zinc-900 hover:bg-zinc-100`;
    }

    if (isActive) {
      return mobile
        ? `${base} bg-slate-700 text-white`
        : `${base} bg-slate-700 text-white shadow-xs`;
    }
    return mobile
      ? `${base} text-slate-200 hover:text-white hover:bg-slate-800`
      : `${base} text-slate-200 hover:text-white hover:bg-slate-800`;
  }

  ngOnInit(): void {
    if (this.isAuthenticated()) {
      this.authService.ensureCurrentUserLoaded();
    }
  }

  toggleMobileMenu(): void {
    this.mobileMenuOpen.update(open => !open);
  }

  closeMobileMenu(): void {
    this.mobileMenuOpen.set(false);
  }

  toggleNotifications(): void {
    this.showNotifications.update(s => !s);
    if (this.showNotifications()) {
      setTimeout(() => this.notificationPanel()?.ensureLoaded(), 50);
    }
  }

  logout(): void {
    this.authService.logout();
  }
}
