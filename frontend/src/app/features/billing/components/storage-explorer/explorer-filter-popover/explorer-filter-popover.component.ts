import { Component, input, output, computed, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';

@Component({
  selector: 'app-explorer-filter-popover',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block min-w-0' },
  imports: [CommonModule, FormsModule],
  templateUrl: './explorer-filter-popover.component.html',
})
export class ExplorerFilterPopoverComponent {
  readonly folderName = input<string>('All Storage');
  readonly folderType = input<string>('ALL');
  readonly totalItems = input<number>(0);
  readonly searchQuery = input<string>('');
  readonly viewMode = input<'LIST' | 'GRID'>('LIST');
  readonly selectedTag = input<string>('ALL');

  readonly searchChange = output<string>();
  readonly searchSubmit = output<void>();
  readonly viewModeChange = output<'LIST' | 'GRID'>();
  readonly tagChange = output<string>();

  readonly supportsCoverFilter = computed(() => {
    const type = this.folderType();
    return type === 'ALL' || type === 'EVENTS' || type === 'DELETED_MEDIA';
  });
}
