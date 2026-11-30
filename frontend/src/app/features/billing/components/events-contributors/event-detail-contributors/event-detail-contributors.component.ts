import { Component, input, output, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { BillingDashboardResponse } from '../../../../../core/api/services/billing-api.service';
import { InfiniteScrollTriggerComponent } from '../../../../../shared/components/infinite-scroll-trigger/infinite-scroll-trigger.component';
import { UserAvatarComponent } from '../../../../../shared/components/user-avatar/user-avatar.component';
import { formatCurrency } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-event-detail-contributors',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, InfiniteScrollTriggerComponent, UserAvatarComponent],
  templateUrl: './event-detail-contributors.component.html',
})
export class EventDetailContributorsComponent {
  readonly eventItem = input.required<BillingDashboardResponse['eventBreakdown'][number]>();
  readonly contributors = input<NonNullable<BillingDashboardResponse['eventBreakdown'][number]['contributors']>>([]);
  readonly isLoading = input<boolean>(false);
  readonly isLoadingMore = input<boolean>(false);
  readonly hasMore = input<boolean>(false);
  readonly totalCount = input<number>(0);

  readonly loadMore = output<void>();

  readonly formatCurrency = formatCurrency;
}
