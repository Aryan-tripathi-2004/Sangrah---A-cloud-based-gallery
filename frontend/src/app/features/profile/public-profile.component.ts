import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { forkJoin, of } from 'rxjs';
import { catchError, map, switchMap } from 'rxjs/operators';
import { Event, MediaItem, PublicProfileResponse, UserEventMediaItem } from '../../core/api/models/api.models';
import { EventApiService } from '../../core/api/services/event-api.service';
import { GalleryApiService } from '../../core/api/services/gallery-api.service';
import { UserApiService } from '../../core/api/services/user-api.service';
import { AuthService } from '../../core/auth/auth.service';
import { extractErrorMessage } from '../../core/errors/api-error.model';
import { UserAvatarComponent } from '../../shared/components/user-avatar/user-avatar.component';
import { LayoutComponent } from '../../shared/layout/layout.component';
import { MediaDownloadService } from '../../shared/services/media-download.service';
import { UiToastService } from '../../shared/ui/toast.service';
import { UiEmptyStateComponent } from '../../shared/ui/ui-empty-state.component';
import { MediaPreviewModalComponent } from '../gallery/components/media-preview-modal.component';
import { ProfileMediaCardComponent } from './components/profile-media-card/profile-media-card.component';
import {
  ProfileMediaItem,
  mapGalleryItemToProfileMedia,
  mapUserEventMediaToProfileMedia,
  mergeProfileMediaChronologically,
  mergeUniqueByKey,
  mergeUniqueEvents,
  normalizePagedEvents,
  resolveGalleryPageMeta,
} from './models/profile-media.model';

const PUBLIC_EVENTS_PAGE_SIZE = 24;
const PUBLIC_MEDIA_PAGE_SIZE = 48;

@Component({
  selector: 'app-public-profile',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    RouterLink,
    LayoutComponent,
    UserAvatarComponent,
    UiEmptyStateComponent,
    ProfileMediaCardComponent,
    MediaPreviewModalComponent,
  ],
  templateUrl: './public-profile.component.html',
})
export class PublicProfileComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly userApi = inject(UserApiService);
  private readonly eventApi = inject(EventApiService);
  private readonly galleryApi = inject(GalleryApiService);
  private readonly authService = inject(AuthService);
  private readonly downloadService = inject(MediaDownloadService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly loading = signal(true);
  readonly notFound = signal(false);
  readonly profile = signal<PublicProfileResponse | null>(null);
  readonly events = signal<Event[]>([]);
  readonly totalEventsCount = signal(0);
  readonly hasMoreEvents = signal(false);
  readonly loadingMoreEvents = signal(false);
  private readonly eventsPage = signal(0);

  readonly galleryItems = signal<MediaItem[]>([]);
  readonly galleryTotalCount = signal(0);
  readonly hasMoreGallery = signal(false);
  private readonly galleryPage = signal(0);

  readonly eventMediaItems = signal<UserEventMediaItem[]>([]);
  readonly eventMediaTotalCount = signal(0);
  readonly hasMoreEventMedia = signal(false);
  private readonly eventMediaPage = signal(0);

  readonly loadingMoreMedia = signal(false);
  readonly activeTab = signal<'events' | 'media'>('events');
  readonly previewItem = signal<ProfileMediaItem | null>(null);
  private readonly resolvedViewerId = signal<string | null>(null);

  readonly isOwnProfile = computed(() => {
    const viewerId = this.authService.currentUser()?.id || this.resolvedViewerId();
    const target = this.profile();
    return Boolean(this.authService.isAuthenticated() && viewerId && target?.userId && viewerId === target.userId);
  });

  readonly profileMedia = computed<ProfileMediaItem[]>(() => {
    const own = this.isOwnProfile();
    const mappedGallery = own
      ? this.galleryItems().map((item) =>
          mapGalleryItemToProfileMedia(
            item,
            this.galleryApi.getGalleryMediaFile(item.id),
            this.galleryApi.getGalleryMediaDownloadUrl(item.id)
          )
        )
      : [];

    const mappedEvents = this.eventMediaItems()
      .filter((item) => own || (item.eventVisibility || '').toUpperCase() === 'PUBLIC')
      .map((item) => {
        const mediaId = item.mediaId || item.id;
        return mapUserEventMediaToProfileMedia(
          item,
          this.eventApi.getEventMediaFileUrl(item.eventId, mediaId),
          this.eventApi.getEventMediaDownloadUrl(item.eventId, mediaId)
        );
      });

    return mergeProfileMediaChronologically(mappedGallery, mappedEvents);
  });

  readonly hasMoreMedia = computed(() =>
    this.isOwnProfile() ? (this.hasMoreGallery() || this.hasMoreEventMedia()) : this.hasMoreEventMedia()
  );

  readonly totalMediaCount = computed(() => {
    if (!this.isOwnProfile()) {
      return Math.max(this.profileMedia().length, this.eventMediaTotalCount());
    }
    return Math.max(
      this.profileMedia().length,
      this.galleryTotalCount() + this.eventMediaTotalCount()
    );
  });

  ngOnInit(): void {
    this.route.paramMap
      .pipe(
        switchMap((params) => {
          const username = params.get('username') || '';
          if (!username) return of(null);
          this.loading.set(true);
          this.notFound.set(false);
          return this.userApi.getPublicProfile(username).pipe(catchError(() => of(null)));
        }),
        switchMap((profileRes) => {
          if (!profileRes) {
            this.notFound.set(true);
            return of({
              profileRes: null,
              viewerId: null as string | null,
              eventsPage: { items: [] as Event[], totalElements: 0, hasMore: false },
              eventMedia: { items: [] as UserEventMediaItem[], totalElements: 0, hasMore: false },
              galleryMedia: { items: [] as MediaItem[], totalElements: 0, hasMore: false },
            });
          }

          const cachedViewerId = this.authService.currentUser()?.id ?? null;
          const viewerId$ =
            this.authService.isAuthenticated() && !cachedViewerId
              ? this.userApi.getProfile().pipe(
                  map((u) => u?.id ?? null),
                  catchError(() => of(null))
                )
              : of(cachedViewerId);

          return viewerId$.pipe(
            switchMap((viewerId) => {
              const targetUserId = profileRes.userId || null;
              const own = Boolean(
                this.authService.isAuthenticated() && viewerId && targetUserId && viewerId === targetUserId
              );

              if ((!profileRes.isProfilePublic && !own) || !targetUserId) {
                return of({
                  profileRes,
                  viewerId,
                  eventsPage: { items: [] as Event[], totalElements: 0, hasMore: false },
                  eventMedia: { items: [] as UserEventMediaItem[], totalElements: 0, hasMore: false },
                  galleryMedia: { items: [] as MediaItem[], totalElements: 0, hasMore: false },
                });
              }

              return forkJoin({
                eventsPage: (own
                  ? this.eventApi.getMyEvents(0, PUBLIC_EVENTS_PAGE_SIZE)
                  : this.eventApi.getPublicProfileEvents(targetUserId, 0, PUBLIC_EVENTS_PAGE_SIZE)
                ).pipe(
                  map((r) => normalizePagedEvents(r)),
                  catchError(() => of({ items: [] as Event[], totalElements: 0, hasMore: false }))
                ),
                eventMedia: this.eventApi
                  .getUserProfileMedia(targetUserId, 0, PUBLIC_MEDIA_PAGE_SIZE)
                  .pipe(
                    map((r) => ({
                      items: r?.items || [],
                      totalElements:
                        typeof r?.totalElements === 'number' ? r.totalElements : (r?.items?.length || 0),
                      hasMore: Boolean(r?.hasMore),
                    })),
                    catchError(() => of({ items: [] as UserEventMediaItem[], totalElements: 0, hasMore: false }))
                  ),
                galleryMedia: own
                  ? this.galleryApi.listGalleryMedia(0, PUBLIC_MEDIA_PAGE_SIZE).pipe(
                      map((r) => {
                        const items = r?.items || [];
                        const meta = resolveGalleryPageMeta(r, items.length);
                        return { items, ...meta };
                      }),
                      catchError(() => of({ items: [] as MediaItem[], totalElements: 0, hasMore: false }))
                    )
                  : of({ items: [] as MediaItem[], totalElements: 0, hasMore: false }),
              }).pipe(map((data) => ({ profileRes, viewerId, ...data })));
            })
          );
        }),
        takeUntilDestroyed(this.destroyRef)
      )
      .subscribe(({ profileRes, viewerId, eventsPage, eventMedia, galleryMedia }) => {
        this.resolvedViewerId.set(viewerId);
        this.profile.set(profileRes);

        this.eventsPage.set(0);
        this.events.set(eventsPage.items);
        this.totalEventsCount.set(eventsPage.totalElements);
        this.hasMoreEvents.set(eventsPage.hasMore);

        this.eventMediaPage.set(0);
        this.eventMediaItems.set(eventMedia.items);
        this.eventMediaTotalCount.set(eventMedia.totalElements);
        this.hasMoreEventMedia.set(eventMedia.hasMore);

        this.galleryPage.set(0);
        this.galleryItems.set(galleryMedia.items);
        this.galleryTotalCount.set(galleryMedia.totalElements);
        this.hasMoreGallery.set(galleryMedia.hasMore);

        this.loading.set(false);
      });
  }

  loadMoreEvents(): void {
    const targetUserId = this.profile()?.userId;
    if (!targetUserId || !this.hasMoreEvents() || this.loadingMoreEvents()) {
      return;
    }
    const nextPage = this.eventsPage() + 1;
    this.loadingMoreEvents.set(true);

    const req$ = this.isOwnProfile()
      ? this.eventApi.getMyEvents(nextPage, PUBLIC_EVENTS_PAGE_SIZE)
      : this.eventApi.getPublicProfileEvents(targetUserId, nextPage, PUBLIC_EVENTS_PAGE_SIZE);

    req$
      .pipe(
        map((r) => normalizePagedEvents(r)),
        catchError(() => {
          this.toast.error('Failed to load additional events.');
          return of(null);
        }),
        takeUntilDestroyed(this.destroyRef)
      )
      .subscribe((page) => {
        this.loadingMoreEvents.set(false);
        if (!page) return;
        this.eventsPage.set(nextPage);
        this.events.update((curr) => mergeUniqueEvents(curr, page.items));
        this.totalEventsCount.set(Math.max(page.totalElements, this.events().length));
        this.hasMoreEvents.set(page.hasMore);
      });
  }

  loadMoreMedia(): void {
    const targetUserId = this.profile()?.userId;
    if (!targetUserId || !this.hasMoreMedia() || this.loadingMoreMedia()) {
      return;
    }

    const own = this.isOwnProfile();
    const nextGalleryPage = this.galleryPage() + 1;
    const nextEventMediaPage = this.eventMediaPage() + 1;
    this.loadingMoreMedia.set(true);

    const gallery$ =
      own && this.hasMoreGallery()
        ? this.galleryApi.listGalleryMedia(nextGalleryPage, PUBLIC_MEDIA_PAGE_SIZE).pipe(
            catchError(() => {
              this.toast.error('Failed to load additional gallery items.');
              return of(null);
            })
          )
        : of(null);

    const eventMedia$ = this.hasMoreEventMedia()
      ? this.eventApi.getUserProfileMedia(targetUserId, nextEventMediaPage, PUBLIC_MEDIA_PAGE_SIZE).pipe(
          catchError(() => {
            this.toast.error('Failed to load additional event media.');
            return of(null);
          })
        )
      : of(null);

    forkJoin({ gallery: gallery$, eventMedia: eventMedia$ })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(({ gallery, eventMedia }) => {
        this.loadingMoreMedia.set(false);

        if (gallery) {
          this.galleryPage.set(nextGalleryPage);
          const merged = mergeUniqueByKey(this.galleryItems(), gallery.items || [], (m) => m.id);
          this.galleryItems.set(merged);
          const meta = resolveGalleryPageMeta(gallery, merged.length);
          this.galleryTotalCount.set(meta.totalElements);
          this.hasMoreGallery.set(meta.hasMore);
        }

        if (eventMedia) {
          this.eventMediaPage.set(nextEventMediaPage);
          const merged = mergeUniqueByKey(
            this.eventMediaItems(),
            eventMedia.items || [],
            (m) => `${m.eventId}:${m.mediaId || m.id}`
          );
          this.eventMediaItems.set(merged);
          this.eventMediaTotalCount.set(
            typeof eventMedia.totalElements === 'number' ? eventMedia.totalElements : merged.length
          );
          this.hasMoreEventMedia.set(Boolean(eventMedia.hasMore));
        }
      });
  }

  getCoverUrl(mediaId: string): string {
    return this.eventApi.getMediaFileUrl(mediaId);
  }

  downloadMedia(item: ProfileMediaItem): void {
    this.downloadService
      .downloadFile(item.downloadUrl, item.fileName)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        error: (err) => this.toast.error(extractErrorMessage(err, 'Failed to download media.')),
      });
  }
}
