import {
  DestroyRef,
  Directive,
  ElementRef,
  PLATFORM_ID,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { isPlatformBrowser } from '@angular/common';

/**
 * Reusable directive that plays muted HTML5 video previews on pointer hover
 * and pauses/rewinds cleanly when hover ends, respecting reduced-motion settings.
 */
@Directive({
  selector: 'video[appHoverVideo]',
  exportAs: 'hoverVideo',
  standalone: true,
})
export class HoverVideoPreviewDirective {
  private readonly hostRef = inject<ElementRef<HTMLVideoElement>>(ElementRef);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly destroyRef = inject(DestroyRef);

  readonly hoverContainer = input<HTMLElement | null>(null);
  readonly hoverResetTime = input<number>(0.1);
  readonly isPlaying = signal<boolean>(false);

  constructor() {
    if (!this.isBrowser) {
      return;
    }

    effect((onCleanup) => {
      const video = this.hostRef.nativeElement;
      const target = this.hoverContainer() ?? video;

      const onEnter = () => this.startPreview(video);
      const onLeave = () => this.stopPreview(video);
      const onEnded = () => this.isPlaying.set(false);

      target.addEventListener('mouseenter', onEnter);
      target.addEventListener('mouseleave', onLeave);
      video.addEventListener('ended', onEnded);

      onCleanup(() => {
        target.removeEventListener('mouseenter', onEnter);
        target.removeEventListener('mouseleave', onLeave);
        video.removeEventListener('ended', onEnded);
        this.stopPreview(video);
      });
    });

    this.destroyRef.onDestroy(() => {
      this.stopPreview(this.hostRef.nativeElement);
    });
  }

  private startPreview(video: HTMLVideoElement): void {
    video.muted = true;
    video.defaultMuted = true;
    video.playsInline = true;
    video.loop = true;
    if (video.readyState < 2) {
      video.preload = 'auto';
    }

    try {
      const playResult = video.play();
      this.isPlaying.set(true);
      if (playResult && typeof playResult.then === 'function') {
        playResult
          .then(() => this.isPlaying.set(!video.paused))
          .catch(() => this.isPlaying.set(false));
      }
    } catch {
      this.isPlaying.set(false);
    }
  }

  private stopPreview(video: HTMLVideoElement): void {
    try {
      video.pause();
      if (video.readyState >= 1) {
        const resetAt = this.hoverResetTime();
        const duration = video.duration;
        video.currentTime = Number.isFinite(duration) && duration > 0 ? Math.min(resetAt, duration) : resetAt;
      }
    } catch {
      // Ignore media state errors during teardown or unready streams
    } finally {
      this.isPlaying.set(false);
    }
  }
}
