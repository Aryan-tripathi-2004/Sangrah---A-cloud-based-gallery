import { Component, computed, inject, input, output, signal, ChangeDetectionStrategy } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivityLogResponse } from '../../../../../core/api/services/billing-api.service';
import { EventApiService } from '../../../../../core/api/services/event-api.service';
import { ActivityTimelineRowComponent } from '../../../../../shared/components/activity-timeline/activity-timeline-row.component';
import { InfiniteScrollTriggerComponent } from '../../../../../shared/components/infinite-scroll-trigger/infinite-scroll-trigger.component';
import { UserAvatarComponent } from '../../../../../shared/components/user-avatar/user-avatar.component';
import { formatSignedBytes } from '../../../utils/billing-format.utils';
import {
  ActivityEntry,
  describeActivityPrimary,
  describeActivitySecondary,
  groupActivityLogsByDate,
  resolveActivityVisual,
} from '../../activity-logs/activity-log.utils';

@Component({
  selector: 'app-event-detail-activity',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, ActivityTimelineRowComponent, InfiniteScrollTriggerComponent, UserAvatarComponent],
  templateUrl: './event-detail-activity.component.html',
})
export class EventDetailActivityComponent {
  private readonly eventApi = inject(EventApiService);

  readonly activities = input<ActivityLogResponse['logs']>([]);
  readonly isLoading = input<boolean>(false);
  readonly isLoadingMore = input<boolean>(false);
  readonly hasMore = input<boolean>(false);
  readonly totalCount = input<number>(0);
  readonly selectedFilter = input<'ALL' | 'UPLOAD' | 'DELETE' | 'COVER'>('ALL');
  readonly searchQuery = input<string>('');

  readonly filterChange = output<'ALL' | 'UPLOAD' | 'DELETE' | 'COVER'>();
  readonly searchChange = output<string>();
  readonly loadMore = output<void>();

  readonly formatSignedBytes = formatSignedBytes;
  readonly resolveVisual = resolveActivityVisual;
  readonly describePrimary = describeActivityPrimary;
  readonly describeSecondary = describeActivitySecondary;

  private readonly failedThumbIds = signal<Set<string>>(new Set());

  readonly groupedActivities = computed(() => groupActivityLogsByDate(this.activities()));

  getPreviewMediaId(act: ActivityEntry): string | null {
    const action = (act.action || '').toUpperCase();
    if (action.includes('DELETE') || (act.mediaType || '').toUpperCase() === 'VIDEO') {
      return null;
    }
    const candidate = act.mediaId || act.mediaPreviewIds?.[0] || null;
    if (!candidate || this.failedThumbIds().has(candidate)) {
      return null;
    }
    return candidate;
  }

  getThumbUrl(mediaId: string): string {
    return this.eventApi.getMediaFileUrl(mediaId);
  }

  onThumbError(mediaId: string): void {
    this.failedThumbIds.update((prev) => {
      if (prev.has(mediaId)) return prev;
      const next = new Set(prev);
      next.add(mediaId);
      return next;
    });
  }

  getDeltaBytes(act: ActivityEntry): number {
    return act.storageChangeBytes ?? act.sizeDeltaBytes ?? 0;
  }
}
