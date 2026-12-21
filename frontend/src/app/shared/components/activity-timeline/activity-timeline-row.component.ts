import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { DatePipe } from '@angular/common';
import { ActivityActionIconComponent } from './activity-action-icon.component';
import { ActivityVisualKind } from './activity-timeline.utils';

/**
 * Shared chronological list-item (`li[appActivityTimelineRow]`) implementing the connected
 * vertical dot-and-line sequence, leading `hh:mm a` timestamp, and action icon badge.
 */
@Component({
  selector: 'li[appActivityTimelineRow]',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'group/row relative flex items-stretch gap-3 sm:gap-4' },
  imports: [DatePipe, ActivityActionIconComponent],
  templateUrl: './activity-timeline-row.component.html',
})
export class ActivityTimelineRowComponent {
  readonly timestamp = input.required<string>();
  readonly isFirst = input<boolean>(false);
  readonly isLast = input<boolean>(false);
  readonly visualKind = input<ActivityVisualKind>('default');
  readonly showTime = input<boolean>(true);
}
