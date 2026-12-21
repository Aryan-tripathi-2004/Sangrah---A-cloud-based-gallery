import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { EventActivityItem } from '../../../core/api/models/api.models';
import { EventApiService } from '../../../core/api/services/event-api.service';
import { ActivityTimelineRowComponent } from '../../../shared/components/activity-timeline/activity-timeline-row.component';
import {
  ActivityVisualKind,
  formatSignedStorageBytes,
  groupTimelineItemsByDate,
  resolveTimelineActionVisual,
} from '../../../shared/components/activity-timeline/activity-timeline.utils';
import { UserAvatarComponent } from '../../../shared/components/user-avatar/user-avatar.component';
import { UiEmptyStateComponent } from '../../../shared/ui/ui-empty-state.component';

const EVENT_ACTION_TEMPLATES: Readonly<Record<string, (fileName?: string) => string>> = {
  EVENT_CREATED: () => 'created this event',
  EVENT_UPDATED: () => 'updated event details',
  COVER_UPLOADED: (file) => (file ? `updated event cover (${file})` : 'updated event cover'),
  COVER_DELETED: (file) => (file ? `removed event cover (${file})` : 'removed event cover'),
  MEDIA_UPLOADED: (file) => (file ? `uploaded ${file}` : 'uploaded media'),
  MEDIA_APPROVED: (file) => (file ? `approved ${file}` : 'approved submitted media'),
  MEDIA_REJECTED: (file) => (file ? `rejected ${file}` : 'rejected submitted media'),
  MEDIA_DELETED: (file) => (file ? `deleted ${file}` : 'deleted media'),
  COLLABORATOR_ADDED: () => 'added a collaborator',
  COLLABORATOR_REMOVED: () => 'removed a collaborator',
  PERMISSIONS_UPDATED: () => 'updated collaborator permissions',
  GUEST_ADDED: () => 'approved event access',
  GUEST_REMOVED: () => 'removed event access',
};

/**
 * Renders the Event Activity tab using the shared unboxed, date-grouped dot-and-line
 * chronological timeline pattern with actor avatars and media previews.
 */
@Component({
  selector: 'app-event-activity-timeline',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block' },
  imports: [ActivityTimelineRowComponent, UserAvatarComponent, UiEmptyStateComponent],
  templateUrl: './event-activity-timeline.component.html',
})
export class EventActivityTimelineComponent {
  private readonly eventApi = inject(EventApiService);

  readonly eventId = input.required<string>();
  readonly activities = input.required<readonly EventActivityItem[]>();
  readonly isLoading = input<boolean>(false);
  readonly isForbidden = input<boolean>(false);

  readonly formatSignedBytes = formatSignedStorageBytes;

  private readonly failedThumbIds = signal<Set<string>>(new Set());

  readonly groupedActivities = computed(() => groupTimelineItemsByDate(this.activities()));

  resolveVisual(item: EventActivityItem): ActivityVisualKind {
    return resolveTimelineActionVisual(item.actionType);
  }

  describePrimary(item: EventActivityItem): string {
    const act = (item.actionType || '').toUpperCase();
    const file = item.fileName?.trim() || undefined;
    const formatter = EVENT_ACTION_TEMPLATES[act];
    if (formatter) {
      return formatter(file);
    }
    const readable = (item.actionType || 'activity').replaceAll('_', ' ').toLowerCase();
    return file ? `${readable} (${file})` : readable;
  }

  describeSecondary(item: EventActivityItem): string {
    return (item.details || '').trim();
  }

  canShowThumbnail(item: EventActivityItem): boolean {
    if (!item.mediaId || !this.eventId()) {
      return false;
    }
    const act = (item.actionType || '').toUpperCase();
    if (act.includes('DELETE')) {
      return false;
    }
    if ((item.mediaType || '').toUpperCase() === 'VIDEO') {
      return false;
    }
    return !this.failedThumbIds().has(item.mediaId);
  }

  getThumbUrl(mediaId: string): string {
    return this.eventApi.getEventMediaFileUrl(this.eventId(), mediaId);
  }

  onThumbError(mediaId: string): void {
    this.failedThumbIds.update((prev) => {
      if (prev.has(mediaId)) return prev;
      const next = new Set(prev);
      next.add(mediaId);
      return next;
    });
  }

  getDeltaBytes(item: EventActivityItem): number {
    return item.signedSizeDeltaBytes ?? 0;
  }
}
