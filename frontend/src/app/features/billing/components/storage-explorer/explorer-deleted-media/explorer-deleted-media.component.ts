import { Component, input, output, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';

@Component({
  selector: 'app-explorer-deleted-media',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './explorer-deleted-media.component.html',
})
export class ExplorerDeletedMediaComponent {
  readonly mediaId = input.required<string>();
  readonly compact = input<boolean>(true);

  readonly restoreRequested = output<{ mediaId: string; event: Event }>();
  readonly permanentDeleteRequested = output<{ mediaId: string; event: Event }>();
}
