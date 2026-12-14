import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Event } from '../../../../core/api/models/api.models';
import { EventApiService } from '../../../../core/api/services/event-api.service';

@Component({
  selector: 'app-profile-event-card',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './profile-event-card.component.html',
})
export class ProfileEventCardComponent {
  private readonly eventApi = inject(EventApiService);

  readonly event = input.required<Event>();
  readonly isOwner = input<boolean>(true);
  readonly menuOpen = input<boolean>(false);

  readonly cardClicked = output<Event>();
  readonly menuToggled = output<string>();
  readonly shareRequested = output<Event>();
  readonly qrRequested = output<Event>();
  readonly deleteRequested = output<Event>();

  getCoverUrl(): string | null {
    const id = this.event().coverImageId;
    return id ? this.eventApi.getMediaFileUrl(id) : null;
  }

  visibilityLabel(): string {
    const v = (this.event().visibility || 'PRIVATE').toUpperCase();
    if (v === 'PUBLIC') return 'Public';
    if (v === 'PROTECTED') return 'Protected';
    return 'Private';
  }

  photoCount(): number {
    return this.event().photoCount ?? 0;
  }

  videoCount(): number {
    return this.event().videoCount ?? 0;
  }
}
