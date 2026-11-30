import { Component, ChangeDetectionStrategy, input, output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivityLogResponse } from '../../../../../core/api/services/billing-api.service';
import { InfiniteScrollTriggerComponent } from '../../../../../shared/components/infinite-scroll-trigger/infinite-scroll-trigger.component';
import { UserAvatarComponent } from '../../../../../shared/components/user-avatar/user-avatar.component';
import { formatSignedBytes } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-activity-log-table',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, FormsModule, InfiniteScrollTriggerComponent, UserAvatarComponent],
  templateUrl: './activity-log-table.component.html',
})
export class ActivityLogTableComponent {
  readonly logs = input.required<ActivityLogResponse['logs']>();
  readonly searchQuery = input<string>('');
  readonly totalElements = input<number>(0);
  readonly isLoading = input<boolean>(false);
  readonly isLoadingMore = input<boolean>(false);
  readonly hasMore = input<boolean>(false);
  readonly errorMessage = input<string | null>(null);

  readonly searchChange = output<string>();
  readonly searchSubmit = output<void>();
  readonly retryRequested = output<void>();
  readonly loadMoreRequested = output<void>();

  readonly formatSignedBytes = formatSignedBytes;
}
