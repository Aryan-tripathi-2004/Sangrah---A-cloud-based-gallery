import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { FormsModule } from '@angular/forms';

export type BulkDownloadMode = 'individual' | 'zip';

/**
 * Sticky bottom floating white-themed selection toolbar shared across Gallery and Events
 * so bulk selection controls stay visible regardless of scroll depth.
 */
@Component({
  selector: 'app-floating-selection-bar',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule],
  templateUrl: './floating-selection-bar.component.html',
})
export class FloatingSelectionBarComponent {
  readonly open = input.required<boolean>();
  readonly selectedCount = input.required<number>();
  readonly totalVisibleCount = input<number>(0);
  readonly busy = input<boolean>(false);
  readonly toolbarLabel = input<string>('Bulk media selection actions');

  readonly showFavorite = input<boolean>(false);
  readonly showDownload = input<boolean>(true);
  readonly allowZipDownload = input<boolean>(true);
  readonly downloadMode = input<BulkDownloadMode>('individual');
  readonly showRestore = input<boolean>(false);
  readonly showDelete = input<boolean>(true);
  readonly deleteLabel = input<string>('Delete');

  readonly selectAll = output<void>();
  readonly clear = output<void>();
  readonly closeRequested = output<void>();
  readonly favoriteRequested = output<void>();
  readonly downloadModeChange = output<BulkDownloadMode>();
  readonly downloadRequested = output<void>();
  readonly restoreRequested = output<void>();
  readonly deleteRequested = output<void>();
}
