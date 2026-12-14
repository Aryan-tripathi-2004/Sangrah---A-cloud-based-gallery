import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivityLogResponse } from '../../../../../core/api/services/billing-api.service';
import { EventApiService } from '../../../../../core/api/services/event-api.service';
import { ActivityTimelineRowComponent } from '../../../../../shared/components/activity-timeline/activity-timeline-row.component';
import { InfiniteScrollTriggerComponent } from '../../../../../shared/components/infinite-scroll-trigger/infinite-scroll-trigger.component';
import { formatSignedBytes } from '../../../utils/billing-format.utils';
import {
  ACTIVITY_ACTION_OPTIONS,
  ActivityEntry,
  describeActivityPrimary,
  describeActivitySecondary,
  groupActivityLogsByDate,
  resolveActivityVisual,
} from '../activity-log.utils';

@Component({
  selector: 'app-activity-log-table',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block' },
  imports: [FormsModule, ActivityTimelineRowComponent, InfiniteScrollTriggerComponent],
  templateUrl: './activity-log-table.component.html',
})
export class ActivityLogTableComponent {
  private readonly eventApi = inject(EventApiService);

  readonly logs = input.required<ActivityLogResponse['logs']>();
  readonly actors = input<NonNullable<ActivityLogResponse['actors']>>([]);
  readonly searchQuery = input<string>('');
  readonly selectedAction = input<string>('');
  readonly selectedActorUserId = input<string>('');
  readonly totalElements = input<number>(0);
  readonly isLoading = input<boolean>(false);
  readonly isLoadingMore = input<boolean>(false);
  readonly isExporting = input<boolean>(false);
  readonly hasMore = input<boolean>(false);
  readonly errorMessage = input<string | null>(null);

  readonly searchChange = output<string>();
  readonly actionChange = output<string>();
  readonly actorChange = output<string>();
  readonly searchSubmit = output<void>();
  readonly exportRequested = output<void>();
  readonly retryRequested = output<void>();
  readonly loadMoreRequested = output<void>();

  readonly formatSignedBytes = formatSignedBytes;
  readonly actionOptions = ACTIVITY_ACTION_OPTIONS;
  readonly resolveVisual = resolveActivityVisual;
  readonly describePrimary = describeActivityPrimary;
  readonly describeSecondary = describeActivitySecondary;

  private readonly failedThumbIds = signal<Set<string>>(new Set());

  readonly groupedLogs = computed(() => groupActivityLogsByDate(this.logs()));

  visiblePreviewIds(log: ActivityEntry): string[] {
    if ((log.action || '').toUpperCase() === 'PERMANENT_DELETE') {
      return [];
    }
    const failed = this.failedThumbIds();
    const candidates =
      log.mediaPreviewIds && log.mediaPreviewIds.length > 0
        ? log.mediaPreviewIds.slice(0, 3)
        : log.mediaId
          ? [log.mediaId]
          : [];
    return candidates.filter((id) => Boolean(id) && !failed.has(id));
  }

  onThumbError(mediaId: string): void {
    this.failedThumbIds.update((prev) => {
      if (prev.has(mediaId)) return prev;
      const next = new Set(prev);
      next.add(mediaId);
      return next;
    });
  }

  getExtraCount(log: ActivityEntry): number {
    if ((log.action || '').toUpperCase() === 'PERMANENT_DELETE') {
      return 0;
    }
    const total = log.mediaAffectedCount ?? (log.mediaPreviewIds?.length || 0);
    return Math.max(0, total - 3);
  }

  getThumbUrl(mediaId: string): string {
    return this.eventApi.getMediaFileUrl(mediaId);
  }

  getDeltaBytes(log: ActivityEntry): number {
    return log.storageChangeBytes ?? log.sizeDeltaBytes ?? 0;
  }
}
