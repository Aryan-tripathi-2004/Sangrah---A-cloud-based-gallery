import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MasonryMediaCardComponent } from '../../../../shared/components/masonry-media-card/masonry-media-card.component';
import { ProfileMediaItem, isProfileVideoMedia } from '../../models/profile-media.model';

@Component({
  selector: 'app-profile-media-card',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block break-inside-avoid' },
  imports: [CommonModule, MasonryMediaCardComponent],
  templateUrl: './profile-media-card.component.html',
})
export class ProfileMediaCardComponent {
  readonly item = input.required<ProfileMediaItem>();
  readonly allowDelete = input<boolean>(false);
  readonly allowFavorite = input<boolean>(false);
  readonly showSourceBadge = input<boolean>(true);

  readonly previewRequested = output<ProfileMediaItem>();
  readonly downloadRequested = output<ProfileMediaItem>();
  readonly deleteRequested = output<ProfileMediaItem>();
  readonly favoriteToggled = output<ProfileMediaItem>();

  readonly isVideo = computed(() => {
    const m = this.item();
    return isProfileVideoMedia(m.mediaType, m.mimeType, m.fileName);
  });

  readonly visibilityLabel = computed(() => {
    const m = this.item();
    if (m.source === 'GALLERY') return 'Gallery';
    const vis = (m.eventVisibility || 'PUBLIC').toUpperCase();
    if (vis === 'PRIVATE') return 'Private';
    if (vis === 'PROTECTED') return 'Protected';
    return 'Public';
  });
}
