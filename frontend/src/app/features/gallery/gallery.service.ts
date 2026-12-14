import { Injectable, inject, signal, computed } from '@angular/core';
import { Observable, of, throwError, EMPTY } from 'rxjs';
import { tap, catchError, switchMap, map } from 'rxjs/operators';
import { GalleryApiService, GalleryListFilterOptions } from '../../core/api/services/gallery-api.service';
import {
  GalleryCountsResponse,
  MediaItem,
  PaginatedResponse,
  StorageUsage,
  TimelineGroup,
  TimelineResponse,
} from '../../core/api/models/api.models';

@Injectable({ providedIn: 'root' })
export class GalleryService {
  private readonly api = inject(GalleryApiService);

  public readonly mediaList = signal<MediaItem[]>([]);
  public readonly mediaTotal = signal<number>(0);
  public readonly hasMoreMedia = signal<boolean>(false);
  public readonly counts = signal<GalleryCountsResponse>({
    photos: 0,
    videos: 0,
    favorites: 0,
    trash: 0,
    totalActive: 0,
  });
  public readonly storageUsage = signal<StorageUsage | null>(null);
  public readonly quotaLimitBytes = signal<number>(100 * 1024 * 1024 * 1024); // 100 GB default
  public readonly timeline = signal<TimelineResponse | null>(null);
  public readonly timelineGroups = signal<TimelineGroup[]>([]);
  public readonly currentTimelinePage = signal<number>(0);
  public readonly hasMoreTimeline = signal<boolean>(true);
  public readonly isLoadingMoreTimeline = signal<boolean>(false);
  public readonly loading = signal<boolean>(false);
  public readonly currentTimelineView = signal<'daily' | 'monthly' | 'yearly'>('monthly');

  private lastTimelineFilter: { type?: string; favoritesOnly?: boolean } = {};
  public readonly hasMedia = computed(() => this.mediaList().length > 0);

  loadCounts(): Observable<GalleryCountsResponse> {
    return this.api.getGalleryCounts().pipe(
      tap((c) => this.counts.set(c)),
      catchError(() => of(this.counts()))
    );
  }

  loadMediaList(
    page = 0,
    size = 50,
    options: GalleryListFilterOptions = {}
  ): Observable<GalleryMediaListResponseWrapper> {
    this.loading.set(true);
    return this.api.listGalleryMedia(page, size, options).pipe(
      tap((response) => {
        const items = response.items || [];
        if (page === 0) {
          this.mediaList.set(items);
        } else {
          this.mediaList.update((prev) => [...prev, ...items]);
        }
        this.mediaTotal.set(response.totalElements ?? items.length);
        this.hasMoreMedia.set(Boolean(response.hasNext));
        this.loading.set(false);
      }),
      catchError((error) => {
        this.loading.set(false);
        return throwError(() => error);
      })
    );
  }

  loadStorageUsage(): Observable<StorageUsage> {
    this.api.getGalleryQuota().pipe(
      catchError(() => of(null))
    ).subscribe((q) => {
      if (q?.limitBytes && q.limitBytes > 0) {
        this.quotaLimitBytes.set(q.limitBytes);
      }
    });

    return this.api.getStorageUsageGallery().pipe(
      tap((usage) => {
        this.storageUsage.set(usage);
        if (usage.limitBytes && usage.limitBytes > 0) {
          this.quotaLimitBytes.set(usage.limitBytes);
        }
      }),
      catchError((error) => throwError(() => error))
    );
  }

  loadTimeline(
    view: 'daily' | 'monthly' | 'yearly' = 'monthly',
    page = 0,
    size = 10,
    options: { type?: string; favoritesOnly?: boolean } = {}
  ): Observable<TimelineResponse> {
    if (page === 0) {
      this.loading.set(true);
      this.lastTimelineFilter = options;
    } else {
      this.isLoadingMoreTimeline.set(true);
    }
    this.currentTimelineView.set(view);

    const groupBy = view === 'daily' ? 'DAILY' : view === 'yearly' ? 'YEARLY' : 'MONTHLY';
    return this.api.getGalleryTimeline(groupBy, page, size, options).pipe(
      tap((response) => {
        if (page === 0) {
          this.timelineGroups.set(response.groups || []);
        } else {
          this.timelineGroups.update((prev) => [...prev, ...(response.groups || [])]);
        }
        this.currentTimelinePage.set(page);
        this.hasMoreTimeline.set(response.hasMore ?? false);
        this.timeline.set(response);
        this.loading.set(false);
        this.isLoadingMoreTimeline.set(false);
      }),
      catchError((error) => {
        this.loading.set(false);
        this.isLoadingMoreTimeline.set(false);
        return throwError(() => error);
      })
    );
  }

  loadMoreTimeline(): Observable<TimelineResponse> {
    if (!this.hasMoreTimeline() || this.isLoadingMoreTimeline() || this.loading()) {
      return EMPTY;
    }
    return this.loadTimeline(
      this.currentTimelineView(),
      this.currentTimelinePage() + 1,
      10,
      this.lastTimelineFilter
    );
  }

  loadMoreGroupItems(
    groupBy: 'DAILY' | 'MONTHLY' | 'YEARLY',
    groupDate: string,
    page: number,
    size = 20,
    options: { type?: string; favoritesOnly?: boolean } = {}
  ): Observable<PaginatedResponse<MediaItem>> {
    return this.api.getTimelineGroupItems(groupBy, groupDate, page, size, options);
  }

  deleteMedia(mediaId: string): Observable<{ message: string; mediaId: string }> {
    return this.api.deleteGalleryMedia(mediaId).pipe(
      tap(() => {
        this.mediaList.update((list) => list.filter((m) => m.id !== mediaId));
        this.timelineGroups.update((groups) =>
          groups
            .map((g) => ({
              ...g,
              items: (g.items || []).filter((m) => m.id !== mediaId),
            }))
            .filter((g) => g.items.length > 0)
        );
      }),
      switchMap((res) =>
        this.loadCounts().pipe(
          map(() => res),
          catchError(() => of(res))
        )
      )
    );
  }

  updateItemInMemory(updated: MediaItem): void {
    this.mediaList.update((list) => list.map((m) => (m.id === updated.id ? updated : m)));
    this.timelineGroups.update((groups) =>
      groups.map((g) => ({
        ...g,
        items: (g.items || []).map((m) => (m.id === updated.id ? updated : m)),
      }))
    );
  }
}

type GalleryMediaListResponseWrapper = Awaited<ReturnType<GalleryApiService['listGalleryMedia']> extends Observable<infer R> ? R : never>;
