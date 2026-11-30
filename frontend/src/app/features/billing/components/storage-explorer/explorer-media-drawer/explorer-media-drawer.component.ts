import { Component, input, output, viewChild, ElementRef, OnDestroy, inject, PLATFORM_ID, effect, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { ExplorerMediaItemDTO } from '../../../../../core/api/services/billing-api.service';
import { UserAvatarComponent } from '../../../../../shared/components/user-avatar/user-avatar.component';
import { ExplorerDeletedMediaComponent } from '../explorer-deleted-media/explorer-deleted-media.component';
import { AuthService } from '../../../../../core/auth/auth.service';
import { API_BASE_URL } from '../../../../../core/config/api.tokens';
import { formatBytes, getMediaUrl, installDialogClosedByFallback } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-explorer-media-drawer',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, UserAvatarComponent, ExplorerDeletedMediaComponent],
  templateUrl: './explorer-media-drawer.component.html',
})
export class ExplorerMediaDrawerComponent implements OnDestroy {
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly authService = inject(AuthService);
  private readonly apiBaseUrl = inject(API_BASE_URL);
  private cleanupFallback: (() => void) | null = null;

  readonly media = input<ExplorerMediaItemDTO | null>(null);
  readonly closed = output<void>();
  readonly restoreRequested = output<{ mediaId: string; event: Event }>();
  readonly permanentDeleteRequested = output<{ mediaId: string; event: Event }>();

  readonly drawerRef = viewChild<ElementRef<HTMLDialogElement>>('drawerEl');

  readonly formatBytes = formatBytes;

  getMediaUrl(id: string | null | undefined): string {
    return getMediaUrl(id, this.authService.getToken(), this.apiBaseUrl);
  }

  constructor() {
    effect(() => {
      if (!this.isBrowser) return;
      const item = this.media();
      queueMicrotask(() => {
        const dialog = this.drawerRef()?.nativeElement;
        if (!dialog) return;
        if (!this.cleanupFallback) {
          this.cleanupFallback = installDialogClosedByFallback(dialog);
        }
        if (item && !dialog.open) {
          dialog.showModal();
        } else if (!item && dialog.open) {
          dialog.close();
        }
      });
    });
  }

  onDialogClose(): void {
    const dialog = this.drawerRef()?.nativeElement;
    if (dialog) dialog.returnValue = '';
    this.closed.emit();
  }

  ngOnDestroy(): void {
    this.cleanupFallback?.();
  }
}
