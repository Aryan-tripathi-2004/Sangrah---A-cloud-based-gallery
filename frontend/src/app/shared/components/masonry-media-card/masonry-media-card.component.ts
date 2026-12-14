import { CommonModule } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';
import { HoverVideoPreviewDirective } from '../../directives/hover-video-preview.directive';

/**
 * Reusable masonry tile for photos and videos with hover video preview,
 * adaptive intrinsic height (`h-auto w-full`), error fallback, and slotted overlays.
 */
@Component({
  selector: 'app-masonry-media-card',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block break-inside-avoid' },
  imports: [CommonModule, HoverVideoPreviewDirective],
  templateUrl: './masonry-media-card.component.html',
})
export class MasonryMediaCardComponent {
  readonly src = input.required<string>();
  readonly alt = input<string>('Media item');
  readonly isVideo = input<boolean>(false);
  readonly fallbackLabel = input<string>('MEDIA');
  readonly selected = input<boolean>(false);
  readonly bordered = input<boolean>(false);
  readonly bottomLabel = input<string | null>(null);

  readonly cardClick = output<void>();
  readonly mediaLoaded = output<void>();
  readonly mediaError = output<void>();

  private readonly failedSrc = signal<string | null>(null);
  readonly hasError = computed(() => this.failedSrc() === this.src());

  onCardRootClick(event: MouseEvent): void {
    const target = event.target as HTMLElement | null;
    if (target?.closest('button, a')) {
      return;
    }
    this.cardClick.emit();
  }

  onLoaded(): void {
    if (this.failedSrc() === this.src()) {
      this.failedSrc.set(null);
    }
    this.mediaLoaded.emit();
  }

  onError(): void {
    this.failedSrc.set(this.src());
    this.mediaError.emit();
  }
}
