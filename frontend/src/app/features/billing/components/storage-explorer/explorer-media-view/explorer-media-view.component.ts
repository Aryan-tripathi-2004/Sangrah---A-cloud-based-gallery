import { Component, input, output, inject, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ExplorerMediaItemDTO } from '../../../../../core/api/services/billing-api.service';
import { InfiniteScrollTriggerComponent } from '../../../../../shared/components/infinite-scroll-trigger/infinite-scroll-trigger.component';
import { UserAvatarComponent } from '../../../../../shared/components/user-avatar/user-avatar.component';
import { ExplorerDeletedMediaComponent } from '../explorer-deleted-media/explorer-deleted-media.component';
import { AuthService } from '../../../../../core/auth/auth.service';
import { API_BASE_URL } from '../../../../../core/config/api.tokens';
import { formatBytes, getMediaUrl } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-explorer-media-view',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block min-w-0' },
  imports: [CommonModule, InfiniteScrollTriggerComponent, UserAvatarComponent, ExplorerDeletedMediaComponent],
  templateUrl: './explorer-media-view.component.html',
})
export class ExplorerMediaViewComponent {
  private readonly authService = inject(AuthService);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  readonly items = input<ExplorerMediaItemDTO[]>([]);
  readonly viewMode = input<'LIST' | 'GRID'>('LIST');
  readonly folderType = input<string>('ALL');
  readonly isLoading = input<boolean>(false);
  readonly isLoadingMore = input<boolean>(false);
  readonly hasMore = input<boolean>(false);
  readonly totalItems = input<number>(0);

  readonly mediaSelected = output<ExplorerMediaItemDTO>();
  readonly restoreRequested = output<{ mediaId: string; event: Event }>();
  readonly permanentDeleteRequested = output<{ mediaId: string; event: Event }>();
  readonly loadMore = output<void>();

  readonly formatBytes = formatBytes;

  getMediaUrl(id: string | null | undefined): string {
    return getMediaUrl(id, this.authService.getToken(), this.apiBaseUrl);
  }

  hideOnError(event: Event): void {
    const img = event.target as HTMLElement | null;
    if (img) img.style.display = 'none';
  }
}
