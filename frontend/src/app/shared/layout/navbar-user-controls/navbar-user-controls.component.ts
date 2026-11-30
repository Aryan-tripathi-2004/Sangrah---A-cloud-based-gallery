import { Component, ChangeDetectionStrategy, input, output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { UserAvatarComponent } from '../../components/user-avatar/user-avatar.component';

@Component({
  selector: 'app-navbar-user-controls',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, RouterLink, RouterLinkActive, UserAvatarComponent],
  templateUrl: './navbar-user-controls.component.html',
})
export class NavbarUserControlsComponent {
  readonly displayName = input<string | null | undefined>('');
  readonly avatarUrl = input<string | null | undefined>('');
  readonly unreadCount = input<number>(0);
  readonly showNotifications = input<boolean>(false);
  readonly profileAriaLabel = input<string>('User Profile');
  readonly variant = input<'default' | 'billing'>('default');

  readonly toggleNotifications = output<void>();
  readonly logoutRequested = output<void>();
}
