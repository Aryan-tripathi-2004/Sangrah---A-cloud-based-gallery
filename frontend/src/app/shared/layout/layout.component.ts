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
  readonly showFooter = input<boolean>(false);
  readonly fullBleed = input<boolean>(false);
  readonly shouldShowFooter = computed(() => this.showFooter());
  readonly notificationPanel = viewChild(NotificationPanelComponent);

  readonly isAuthenticated$ = this.authService.isAuthenticated$;
  readonly isAuthenticated = this.authService.isAuthenticated;
  readonly isFullWidthChrome = computed(() => this.variant() === 'billing' || this.isAuthenticated());
  readonly currentUser = this.authService.currentUser;
  readonly unreadCount = this.notificationService.unreadCount;
  readonly showNotifications = signal<boolean>(false);
  readonly mobileMenuOpen = signal<boolean>(false);

  private readonly publicNavLinks: readonly NavbarLink[] = [
    { label: 'Home', route: '/', exact: true },
    { label: 'About', route: '/about', exact: true },
    { label: 'Sign In', route: '/login', exact: true },
    { label: 'Get Started', route: '/signup', exact: true },
  ];

  // Dashboard removed per requirements; post-login primary navigation
  private readonly authNavLinks: readonly NavbarLink[] = [
    { label: 'Events', route: '/events', exact: false },
    { label: 'Gallery', route: '/gallery', exact: false },
    { label: 'Billing', route: '/billing', exact: false },
    { label: 'Requests', route: '/requests', exact: false },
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

  navLinkClasses(isActive: boolean, mobile = false): string {
    const base = mobile
      ? 'block px-3 py-2 rounded-lg text-sm font-medium transition'
      : 'px-3.5 py-1.5 rounded-lg text-sm font-medium transition whitespace-nowrap';

    if (isActive) {
      return `${base} bg-slate-900 text-white shadow-2xs`;
    }
    return `${base} text-slate-600 hover:text-slate-900 hover:bg-slate-100`;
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
