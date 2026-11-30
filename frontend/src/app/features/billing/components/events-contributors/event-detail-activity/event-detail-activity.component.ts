import { Component, input, output, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivityLogResponse } from '../../../../../core/api/services/billing-api.service';
import { InfiniteScrollTriggerComponent } from '../../../../../shared/components/infinite-scroll-trigger/infinite-scroll-trigger.component';
import { UserAvatarComponent } from '../../../../../shared/components/user-avatar/user-avatar.component';
import { formatSignedBytes } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-event-detail-activity',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, FormsModule, InfiniteScrollTriggerComponent, UserAvatarComponent],
  templateUrl: './event-detail-activity.component.html',
})
export class EventDetailActivityComponent {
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
}
