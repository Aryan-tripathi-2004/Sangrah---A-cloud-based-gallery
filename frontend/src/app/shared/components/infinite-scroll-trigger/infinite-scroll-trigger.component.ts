import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  PLATFORM_ID,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';

@Component({
  selector: 'app-infinite-scroll-trigger',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  host: {
    class: 'block w-full sticky left-0'
  },
  template: `
    @if (hasMore()) {
      <div #sentinel class="pt-4 pb-2 flex flex-col items-center justify-center gap-2">
        @if (isLoadingMore()) {
          <div class="inline-flex items-center gap-2 text-xs text-zinc-500">
            <span class="w-4 h-4 rounded-full border-2 border-zinc-300 border-t-zinc-900 animate-spin" aria-hidden="true"></span>
            <progress class="sr-only" aria-label="Loading more items"></progress>
            <span>Loading more...</span>
          </div>
        } @else {
          <button
            type="button"
            (click)="onManualTrigger()"
            class="px-4 py-1.5 rounded-lg border border-zinc-200 bg-white hover:bg-zinc-50 text-zinc-700 hover:text-zinc-900 text-xs font-semibold transition shadow-2xs cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-zinc-900">
            {{ loadMoreLabel() }}
          </button>
        }
      </div>
    } @else if (!isLoading() && itemCount() > 0 && showEndSummary()) {
      <p class="pt-3 pb-1 text-center text-[11px] text-zinc-400">
        @if (totalCount() !== null && totalCount()! > 0) {
          Showing all {{ itemCount() }} of {{ totalCount() }} {{ itemLabel() }}
        } @else {
          All {{ itemCount() }} {{ itemLabel() }} loaded
        }
      </p>
    }
  `
})
export class InfiniteScrollTriggerComponent {
  private readonly platformId = inject(PLATFORM_ID);

  readonly hasMore = input.required<boolean>();
  readonly isLoading = input<boolean>(false);
  readonly isLoadingMore = input<boolean>(false);
  readonly itemCount = input<number>(0);
  readonly totalCount = input<number | null>(null);
  readonly itemLabel = input<string>('items');
  readonly loadMoreLabel = input<string>('Load more');
  readonly showEndSummary = input<boolean>(true);
  readonly rootMargin = input<string>('240px 0px');
  readonly scrollContainer = input<HTMLElement | null>(null);

  readonly loadMore = output<void>();

  readonly sentinel = viewChild<ElementRef<HTMLElement>>('sentinel');

  private readonly isIntersecting = signal<boolean>(false);
  private readonly scrollEpoch = signal<number>(0);
  private lastAutoTriggeredAtCount: number | null = null;

  constructor() {
    // Effect 1: Maintain IntersectionObserver + passive scroll fallback for active sentinel.
    effect((onCleanup) => {
      if (!isPlatformBrowser(this.platformId)) {
        return;
      }

      const sentinelRef = this.sentinel();
      const rootEl = this.scrollContainer();
      const canLoad = this.hasMore();

      if (!canLoad || !sentinelRef) {
        this.isIntersecting.set(false);
        this.lastAutoTriggeredAtCount = null;
        return;
      }

      const el = sentinelRef.nativeElement;

      if (typeof IntersectionObserver !== 'undefined') {
        const observer = new IntersectionObserver(
          (entries) => {
            const visible = entries.some((entry) => entry.isIntersecting);
            this.isIntersecting.set(visible);
            if (!visible) {
              // Leaving intersection zone resets per-count guard so re-entering can retry cleanly.
              this.lastAutoTriggeredAtCount = null;
            }
          },
          {
            root: rootEl,
            rootMargin: this.rootMargin(),
            threshold: 0.01
          }
        );

        observer.observe(el);
        onCleanup(() => observer.disconnect());
      }

      const scrollTarget: EventTarget = rootEl ?? window;
      let rafPending = false;
      const onScroll = () => {
        if (rafPending) {
          return;
        }
        rafPending = true;
        const schedule = typeof requestAnimationFrame === 'function'
          ? requestAnimationFrame
          : (cb: FrameRequestCallback) => window.setTimeout(cb, 16);
        schedule(() => {
          rafPending = false;
          if (this.isSentinelNearViewport(el, rootEl)) {
            this.scrollEpoch.update((v) => v + 1);
          } else {
            this.lastAutoTriggeredAtCount = null;
          }
        });
      };

      scrollTarget.addEventListener('scroll', onScroll, { passive: true });
      onCleanup(() => scrollTarget.removeEventListener('scroll', onScroll));
    });

    // Effect 2: Trigger loadMore whenever ready & sentinel is within trigger margin.
    // Handles both initial viewport underfill and consecutive pages when sentinel stays visible.
    effect((onCleanup) => {
      if (!isPlatformBrowser(this.platformId)) {
        return;
      }

      const sentinelRef = this.sentinel();
      const rootEl = this.scrollContainer();
      const hasMore = this.hasMore();
      const loading = this.isLoading();
      const loadingMore = this.isLoadingMore();
      const count = this.itemCount();
      const intersecting = this.isIntersecting();
      this.scrollEpoch(); // Depend on scroll activity pulses

      if (!hasMore || loading || loadingMore || !sentinelRef) {
        return;
      }

      const shouldTrigger = intersecting || this.isSentinelNearViewport(sentinelRef.nativeElement, rootEl);
      if (!shouldTrigger || this.lastAutoTriggeredAtCount === count) {
        return;
      }

      let cancelled = false;
      onCleanup(() => {
        cancelled = true;
      });

      queueMicrotask(() => {
        if (cancelled) {
          return;
        }
        if (this.hasMore() && !this.isLoading() && !this.isLoadingMore() && this.lastAutoTriggeredAtCount !== this.itemCount()) {
          this.lastAutoTriggeredAtCount = this.itemCount();
          this.loadMore.emit();
        }
      });
    });
  }

  onManualTrigger(): void {
    if (this.hasMore() && !this.isLoading() && !this.isLoadingMore()) {
      this.lastAutoTriggeredAtCount = this.itemCount();
      this.loadMore.emit();
    }
  }

  private isSentinelNearViewport(sentinelEl: HTMLElement, rootEl: HTMLElement | null): boolean {
    if (typeof sentinelEl.getBoundingClientRect !== 'function') {
      return false;
    }
    const sentinelRect = sentinelEl.getBoundingClientRect();
    // Elements detached or display:none have zero geometry; do not auto-trigger blindly.
    if (sentinelRect.width === 0 && sentinelRect.height === 0 && sentinelRect.top === 0 && sentinelRect.bottom === 0) {
      return false;
    }

    const marginPx = this.parseVerticalMarginPx(this.rootMargin());
    if (rootEl) {
      const rootRect = rootEl.getBoundingClientRect();
      return sentinelRect.top <= rootRect.bottom + marginPx && sentinelRect.bottom >= rootRect.top - marginPx;
    }
    const viewportHeight = typeof window !== 'undefined' ? window.innerHeight || document.documentElement.clientHeight : 0;
    return viewportHeight > 0 && sentinelRect.top <= viewportHeight + marginPx && sentinelRect.bottom >= -marginPx;
  }

  private parseVerticalMarginPx(margin: string): number {
    const firstToken = (margin || '240px').trim().split(/\s+/)[0] || '240px';
    const parsed = parseFloat(firstToken);
    return Number.isFinite(parsed) ? Math.max(0, parsed) : 240;
  }
}
