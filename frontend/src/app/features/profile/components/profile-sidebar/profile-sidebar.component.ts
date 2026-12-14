import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { User } from '../../../../core/api/models/api.models';
import { UserAvatarComponent } from '../../../../shared/components/user-avatar/user-avatar.component';

@Component({
  selector: 'app-profile-sidebar',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block w-full lg:w-72 xl:w-[296px] shrink-0 lg:h-full' },
  imports: [CommonModule, RouterLink, UserAvatarComponent],
  templateUrl: './profile-sidebar.component.html',
})
export class ProfileSidebarComponent {
  readonly user = input.required<User>();
  readonly eventsCount = input<number>(0);
  readonly photosCount = input<number>(0);
  readonly videosCount = input<number>(0);
  readonly uploadingAvatar = input<boolean>(false);
  readonly savingVisibility = input<boolean>(false);

  readonly avatarFileSelected = output<globalThis.Event>();
  readonly editProfileRequested = output<void>();
  readonly visibilityToggleRequested = output<void>();
  readonly highlightsRequested = output<void>();
}
