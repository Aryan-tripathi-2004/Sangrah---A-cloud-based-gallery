import {
  Component,
  input,
  output,
  OnInit,
  AfterViewInit,
  OnDestroy,
  inject,
  ChangeDetectionStrategy,
  signal,
  DestroyRef,
  ElementRef,
  viewChild,
  PLATFORM_ID,
  effect,
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MediaItemComponent } from './media-item.component';
import { GalleryService } from '../gallery.service';
import { MediaItem, TimelineGroup } from '../../../core/api/models/api.models';

@Component({
  selector: 'app-timeline-view',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, MediaItemComponent],
  templateUrl: './timeline-view.component.html',
})
export class TimelineViewComponent implements OnInit, AfterViewInit, OnDestroy {
  private readonly gallery = inject(GalleryService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly platformId = inject(PLATFORM_ID);

  readonly viewMode = input<'daily' | 'monthly' | 'yearly'>('monthly');
  readonly typeFilter = input<string | undefined>(undefined);
  readonly favoritesOnly = input<boolean | undefined>(undefined);
  readonly selectionMode = input<boolean>(false);
  readonly selectedIds = input<Set<string>>(new Set());

  readonly preview = output<MediaItem>();
  readonly delete = output<string>();
  readonly toggleFavorite = output<MediaItem>();
  readonly selectionToggled = output<string>();

  readonly scrollSentinel = viewChild<ElementRef<HTMLElement>>('scrollSentinel');

  readonly timelineGroups = this.gallery.timelineGroups;
  readonly loading = this.gallery.loading;
  readonly isLoadingMore = this.gallery.isLoadingMoreTimeline;
  readonly hasMoreGroups = this.gallery.hasMoreTimeline;
  readonly groupLoading = signal<Record<string, boolean>>({});
  readonly expandedGroups = signal<Record<string, boolean>>({});

  private observer: IntersectionObserver | null = null;
  private initialized = false;

  constructor() {
    effect(() => {
      const mode = this.viewMode();
      const type = this.typeFilter();
      const fav = this.favoritesOnly();
      if (this.initialized) {
        this.gallery.loadTimeline(mode, 0, 10, { type, favoritesOnly: fav }).subscribe();
      }
    });
  }

  ngOnInit(): void {
    this.initialized = true;
    this.gallery.loadTimeline(this.viewMode(), 0, 10, {
      type: this.typeFilter(),
      favoritesOnly: this.favoritesOnly(),
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe();
  }

  ngAfterViewInit(): void {
    if (isPlatformBrowser(this.platformId)) {
      this.setupIntersectionObserver();
    }
  }

  ngOnDestroy(): void {
    this.cleanupObserver();
  }

  isGroupExpanded(label: string): boolean {
    if (this.viewMode() === 'daily') return true;
    return Boolean(this.expandedGroups()[label]);
  }

  toggleGroupExpand(group: TimelineGroup): void {
    this.expandedGroups.update((curr) => ({ ...curr, [group.label]: !curr[group.label] }));
  }

  visibleItems(group: TimelineGroup): MediaItem[] {
    const items = group.items || [];
    if (this.isGroupExpanded(group.label)) {
      return items;
    }
    const total = group.totalElements || group.count || items.length;
    return total > 4 ? items.slice(0, 3) : items.slice(0, 4);
  }

  remainingInPreview(group: TimelineGroup): number {
    const total = group.totalElements || group.count || (group.items?.length || 0);
    return total > 4 ? total - 3 : 0;
  }

  loadMoreGroupItems(group: TimelineGroup): void {
    const currentGroupSize = group.items?.length || 0;
    const pageSize = 20;
    const nextPage = Math.floor(currentGroupSize / pageSize);
    const groupBy = this.viewMode() === 'daily' ? 'DAILY' : this.viewMode() === 'yearly' ? 'YEARLY' : 'MONTHLY';

    this.groupLoading.update((curr) => ({ ...curr, [group.label]: true }));
    this.gallery.loadMoreGroupItems(groupBy, group.date || group.label, nextPage, pageSize, {
      type: this.typeFilter(),
      favoritesOnly: this.favoritesOnly(),
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (response) => {
        this.gallery.timelineGroups.update((groups) =>
          groups.map((g) => {
            if (g.label === group.label) {
              const existingIds = new Set((g.items || []).map((i) => i.id));
              const uniqueNew = (response.content || []).filter((i) => !existingIds.has(i.id));
              return {
                ...g,
                items: [...(g.items || []), ...uniqueNew],
                hasMore: response.hasNext ?? !response.last,
              };
            }
            return g;
          })
        );
        this.expandedGroups.update((curr) => ({ ...curr, [group.label]: true }));
        this.groupLoading.update((curr) => ({ ...curr, [group.label]: false }));
      },
      error: () => {
        this.groupLoading.update((curr) => ({ ...curr, [group.label]: false }));
      },
    });
  }

  private setupIntersectionObserver(): void {
    const sentinelEl = this.scrollSentinel()?.nativeElement;
    if (!sentinelEl) {
      setTimeout(() => this.setupIntersectionObserver(), 100);
      return;
    }
    this.cleanupObserver();
    this.observer = new IntersectionObserver((entries) => {
      if (entries[0]?.isIntersecting && this.hasMoreGroups() && !this.isLoadingMore() && !this.loading()) {
        this.gallery.loadMoreTimeline().pipe(takeUntilDestroyed(this.destroyRef)).subscribe();
      }
    }, { rootMargin: '300px 0px', threshold: 0.1 });
    this.observer.observe(sentinelEl);
  }

  private cleanupObserver(): void {
    if (this.observer) {
      this.observer.disconnect();
      this.observer = null;
    }
  }
}
