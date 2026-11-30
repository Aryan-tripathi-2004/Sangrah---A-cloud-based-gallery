import { Component, input, output, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { StorageExplorerOverviewResponse } from '../../../../../core/api/services/billing-api.service';
import { formatBytes } from '../../../utils/billing-format.utils';

export interface SelectedFolder {
  type: string;
  refId?: string;
  name: string;
}

@Component({
  selector: 'app-explorer-folder-tree',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block min-w-0' },
  imports: [CommonModule],
  templateUrl: './explorer-folder-tree.component.html',
})
export class ExplorerFolderTreeComponent {
  readonly folderTree = input.required<StorageExplorerOverviewResponse['folderTree']>();
  readonly selectedFolder = input.required<SelectedFolder>();

  readonly folderSelected = output<SelectedFolder>();

  readonly formatBytes = formatBytes;
}
