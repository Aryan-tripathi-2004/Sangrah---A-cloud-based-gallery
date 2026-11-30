import { Component, input, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { BillingDashboardResponse } from '../../../../../core/api/services/billing-api.service';
import { formatBytes, formatCurrency } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-event-detail-overview',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './event-detail-overview.component.html',
})
export class EventDetailOverviewComponent {
  readonly eventItem = input.required<BillingDashboardResponse['eventBreakdown'][number]>();

  readonly formatBytes = formatBytes;
  readonly formatCurrency = formatCurrency;
}
