import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { ActivityVisualKind } from './activity-timeline.utils';

/**
 * Displays the uniform bordered square icon badge for a chronological activity timeline entry.
 */
@Component({
  selector: 'app-activity-action-icon',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'shrink-0' },
  templateUrl: './activity-action-icon.component.html',
})
export class ActivityActionIconComponent {
  readonly kind = input<ActivityVisualKind>('default');
}
