import { Component, ChangeDetectionStrategy, input, output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink, RouterLinkActive } from '@angular/router';

export interface NavbarLink {
  label: string;
  route: string;
  exact: boolean;
}

@Component({
  selector: 'app-navbar-mobile-menu',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, RouterLink, RouterLinkActive],
  templateUrl: './navbar-mobile-menu.component.html',
})
export class NavbarMobileMenuComponent {
  readonly links = input.required<readonly NavbarLink[]>();
  readonly authenticated = input<boolean>(false);
  readonly variant = input<'default' | 'billing'>('default');
  readonly navLinkClassesFn = input<(isActive: boolean, mobile?: boolean) => string>(() => '');

  readonly closeRequested = output<void>();
  readonly logoutRequested = output<void>();
}
