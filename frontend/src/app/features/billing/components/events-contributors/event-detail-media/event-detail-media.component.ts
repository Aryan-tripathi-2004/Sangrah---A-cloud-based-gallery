import { Component, input, output, inject, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { BillingDashboardResponse, ExplorerMediaItemDTO } from '../../../../../core/api/services/billing-api.service';
import { InfiniteScrollTriggerComponent } from '../../../../../shared/components/infinite-scroll-trigger/infinite-scroll-trigger.component';
import { UserAvatarComponent } from '../../../../../shared/components/user-avatar/user-avatar.component';
import { AuthService } from '../../../../../core/auth/auth.service';
import { API_BASE_URL } from '../../../../../core/config/api.tokens';
import { formatBytes, getMediaUrl } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-event-detail-media',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, FormsModule, InfiniteScrollTriggerComponent, UserAvatarComponent],
  templateUrl: './event-detail-media.component.html',
})
export class EventDetailMediaComponent {
  private readonly authService = inject(AuthService);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  readonly eventItem = input.required<BillingDashboardResponse['eventBreakdown'][number]>();
  readonly items = input<ExplorerMediaItemDTO[]>([]);
  readonly isLoading = input<boolean>(false);
  readonly isLoadingMore = input<boolean>(false);
  readonly hasMore = input<boolean>(false);
  readonly totalCount = input<number>(0);
  readonly selectedFilter = input<'ALL' | 'IMAGE' | 'VIDEO' | 'COVER'>('ALL');
  readonly searchQuery = input<string>('');
  readonly viewMode = input<'GRID' | 'LIST'>('GRID');

  readonly filterChange = output<'ALL' | 'IMAGE' | 'VIDEO' | 'COVER'>();
  readonly searchChange = output<string>();
  readonly viewModeChange = output<'GRID' | 'LIST'>();
  readonly mediaSelected = output<ExplorerMediaItemDTO>();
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
