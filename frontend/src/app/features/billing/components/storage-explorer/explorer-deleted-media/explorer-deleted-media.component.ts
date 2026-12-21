import { Component, input, output, computed, ChangeDetectionStrategy } from '@angular/core';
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
  readonly canRestore = input<boolean>(false);
  readonly canPermanentlyDelete = input<boolean>(false);
  readonly permanentlyDeleted = input<boolean>(false);
  readonly permanentlyDeletedAt = input<string | null | undefined>(null);

  readonly effectiveCanRestore = computed(() => this.canRestore() && !this.permanentlyDeleted());
  readonly effectiveCanPermanentDelete = computed(() => this.canPermanentlyDelete() && !this.permanentlyDeleted());
  readonly isActionable = computed(() => this.effectiveCanRestore() || this.effectiveCanPermanentDelete());

  readonly restoreRequested = output<{ mediaId: string; event: Event }>();
  readonly permanentDeleteRequested = output<{ mediaId: string; event: Event }>();
}
