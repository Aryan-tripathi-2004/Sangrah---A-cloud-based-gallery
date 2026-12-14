import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  HostListener,
  OnInit,
  PLATFORM_ID,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { Router } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { forkJoin, of } from 'rxjs';
import { catchError, map, switchMap } from 'rxjs/operators';
import { Event, MediaItem, User, UserEventMediaItem } from '../../core/api/models/api.models';
import { EventApiService } from '../../core/api/services/event-api.service';
import { GalleryApiService } from '../../core/api/services/gallery-api.service';
import { UserApiService } from '../../core/api/services/user-api.service';
import { extractErrorMessage } from '../../core/errors/api-error.model';
import { isNightlyPurgeWindowError } from '../../core/errors/purge-window.util';
import { ConfirmDialogComponent } from '../../shared/components/confirm-dialog/confirm-dialog.component';
import { LayoutComponent } from '../../shared/layout/layout.component';
import { MediaDownloadService } from '../../shared/services/media-download.service';
import { QrCodeModalComponent } from '../../shared/ui/qr-code-modal.component';
import { PurgeWindowNoticeDialogComponent } from '../../shared/ui/purge-window-notice-dialog.component';
import { ShareModalComponent } from '../../shared/ui/share-modal.component';
import { UiToastService } from '../../shared/ui/toast.service';
import { UiEmptyStateComponent } from '../../shared/ui/ui-empty-state.component';
import { UploadModalComponent } from '../../shared/ui/upload-modal.component';
import { MediaPreviewModalComponent } from '../gallery/components/media-preview-modal.component';
import { EditProfileModalComponent } from './components/edit-profile-modal/edit-profile-modal.component';
import { HighlightsPreviewModalComponent } from './components/highlights-preview-modal/highlights-preview-modal.component';
import { ProfileEventCardComponent } from './components/profile-event-card/profile-event-card.component';
import { ProfileMediaCardComponent } from './components/profile-media-card/profile-media-card.component';
import { ProfileSidebarComponent } from './components/profile-sidebar/profile-sidebar.component';
import {
  ProfileTab,
  ProfileTabRailComponent,
} from './components/profile-tab-rail/profile-tab-rail.component';
import {
  ProfileMediaItem,
  isProfileVideoMedia,
  mapGalleryItemToProfileMedia,
  mapUserEventMediaToProfileMedia,
  mergeProfileMediaChronologically,
  mergeUniqueByKey,
  mergeUniqueEvents,
  normalizePagedEvents,
  resolveGalleryPageMeta,
} from './models/profile-media.model';

const PROFILE_EVENTS_PAGE_SIZE = 24;
const PROFILE_MEDIA_PAGE_SIZE = 48;

@Component({
  selector: 'app-profile',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    CommonModule,
    LayoutComponent,
    UiEmptyStateComponent,
    UploadModalComponent,
    MediaPreviewModalComponent,
    ShareModalComponent,
    QrCodeModalComponent,
    ConfirmDialogComponent,
    PurgeWindowNoticeDialogComponent,
    ProfileSidebarComponent,
    ProfileEventCardComponent,
    ProfileMediaCardComponent,
    ProfileTabRailComponent,
    EditProfileModalComponent,
    HighlightsPreviewModalComponent,
  ],
  templateUrl: './profile.component.html',
})
export class ProfileComponent implements OnInit {
  private readonly userApi = inject(UserApiService);
  private readonly eventApi = inject(EventApiService);
  private readonly galleryApi = inject(GalleryApiService);
  private readonly downloadService = inject(MediaDownloadService);
  private readonly toast = inject(UiToastService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly contentScrollPane = viewChild<ElementRef<HTMLElement>>('contentScrollPane');

  readonly user = signal<User | null>(null);
  readonly createdEvents = signal<Event[]>([]);
  readonly collaboratingEvents = signal<Event[]>([]);
  readonly totalCreatedCount = signal<number>(0);
  readonly totalCollabCount = signal<number>(0);
  readonly hasMoreCreated = signal<boolean>(false);
  readonly hasMoreCollab = signal<boolean>(false);
  readonly loadingMoreEvents = signal<boolean>(false);
  private readonly createdPage = signal<number>(0);
  private readonly collabPage = signal<number>(0);

  readonly galleryItems = signal<MediaItem[]>([]);
  readonly galleryTotalCount = signal<number>(0);
  readonly hasMoreGallery = signal<boolean>(false);
  private readonly galleryPage = signal<number>(0);

  readonly eventMediaItems = signal<UserEventMediaItem[]>([]);
  readonly eventMediaTotalCount = signal<number>(0);
  readonly hasMoreEventMedia = signal<boolean>(false);
  private readonly eventMediaPage = signal<number>(0);
  readonly loadingMoreMedia = signal<boolean>(false);

  readonly loading = signal<boolean>(true);
  readonly loadError = signal<string | null>(null);
  readonly activeTab = signal<ProfileTab>('events');
  readonly showCollaborating = signal<boolean>(false);

  readonly uploadingAvatar = signal<boolean>(false);
  readonly savingVisibility = signal<boolean>(false);
  readonly editProfileOpen = signal<boolean>(false);
  readonly highlightsModalOpen = signal<boolean>(false);
  readonly galleryUploadOpen = signal<boolean>(false);

  readonly menuOpenForEventId = signal<string | null>(null);
  readonly shareEventTarget = signal<Event | null>(null);
  readonly qrEventTarget = signal<Event | null>(null);
  readonly confirmDeleteEvent = signal<{ event: Event; permanent: boolean } | null>(null);

  readonly previewMediaItem = signal<ProfileMediaItem | null>(null);
  readonly shareMediaTarget = signal<MediaItem | null>(null);
  readonly confirmDeleteMedia = signal<ProfileMediaItem | null>(null);

  readonly purgeNotice = signal<{
    open: boolean;
    message: string;
    resumesAt?: string;
    retryPermanentEvent?: Event;
  }>({ open: false, message: '' });

  readonly visibleEvents = computed(() => {
    const owned = this.createdEvents();
    if (!this.showCollaborating()) return owned;
    const seen = new Set(owned.map((e) => e.id || e.eventId));
    const extras = this.collaboratingEvents().filter((e) => !seen.has(e.id || e.eventId));
    return [...owned, ...extras];
  });

  readonly hasMoreVisibleEvents = computed(() =>
    this.showCollaborating()
      ? this.hasMoreCreated() || this.hasMoreCollab()
      : this.hasMoreCreated()
  );

  readonly collabCountDisplay = computed(() =>
    Math.max(this.totalCollabCount(), this.collaboratingEvents().length)
  );

  readonly visibleEventsTotalCount = computed(() => {
    if (!this.showCollaborating()) {
      return Math.max(this.totalCreatedCount(), this.createdEvents().length);
    }
    if (!this.hasMoreCreated() && !this.hasMoreCollab()) {
      return this.visibleEvents().length;
    }
    return Math.max(
      this.visibleEvents().length,
      this.totalCreatedCount() + this.totalCollabCount()
    );
  });

  readonly hasMoreMedia = computed(() => this.hasMoreGallery() || this.hasMoreEventMedia());

  readonly totalMediaCount = computed(() =>
    Math.max(
      this.unifiedProfileMedia().length,
      this.galleryTotalCount() + this.eventMediaTotalCount()
    )
  );

  /**
   * Own profile Media tab displays Personal Gallery + all owned Events media (Public, Protected, Private).
   */
  readonly unifiedProfileMedia = computed<ProfileMediaItem[]>(() => {
    const mappedGallery = this.galleryItems().map((item) =>
      mapGalleryItemToProfileMedia(
        item,
        this.galleryApi.getGalleryMediaFile(item.id),
        this.galleryApi.getGalleryMediaDownloadUrl(item.id)
      )
    );
    const mappedEventMedia = this.eventMediaItems().map((item) => {
      const mediaId = item.mediaId || item.id;
      return mapUserEventMediaToProfileMedia(
        item,
        this.eventApi.getEventMediaFileUrl(item.eventId, mediaId),
        this.eventApi.getEventMediaDownloadUrl(item.eventId, mediaId)
      );
    });
    return mergeProfileMediaChronologically(mappedGallery, mappedEventMedia);
  });

  /**
   * Profile metrics are strictly derived from the user's events (not personal gallery items).
   */
  readonly eventStats = computed(() => {
    const owned = this.createdEvents();
    let photos = 0;
    let videos = 0;
    for (const ev of owned) {
      photos += ev.photoCount ?? 0;
      videos += ev.videoCount ?? 0;
    }
    return {
      events: Math.max(this.totalCreatedCount(), owned.length),
      photos,
      videos,
    };
  });

  ngOnInit(): void {
    this.loadProfileData();
  }

  @HostListener('document:click')
  closeMenus(): void {
    if (this.menuOpenForEventId()) {
      this.menuOpenForEventId.set(null);
    }
  }

  loadProfileData(): void {
    this.loading.set(true);
    this.loadError.set(null);
    let profileError: string | null = null;
    forkJoin({
      profile: this.userApi.getProfile().pipe(
        catchError((err: { error?: { message?: string }; message?: string }) => {
          profileError = err?.error?.message || err?.message || 'Unable to load your profile.';
          return of(null);
        })
      ),
      created: this.eventApi
        .getMyEvents(0, PROFILE_EVENTS_PAGE_SIZE)
        .pipe(catchError(() => of([] as Event[]))),
      collab: this.eventApi
        .getCollaboratingEvents(0, PROFILE_EVENTS_PAGE_SIZE)
        .pipe(catchError(() => of([] as Event[]))),
      gallery: this.galleryApi
        .listGalleryMedia(0, PROFILE_MEDIA_PAGE_SIZE)
        .pipe(catchError(() => of({ count: 0, items: [] as MediaItem[] }))),
    })
      .pipe(
        switchMap((bundle) => {
          if (!bundle.profile?.id) {
            return of({
              ...bundle,
              eventMedia: {
                items: [] as UserEventMediaItem[],
                page: 0,
                size: PROFILE_MEDIA_PAGE_SIZE,
                totalElements: 0,
                totalPages: 0,
                hasMore: false,
              },
            });
          }
          return this.eventApi.getUserProfileMedia(bundle.profile.id, 0, PROFILE_MEDIA_PAGE_SIZE).pipe(
            catchError(() =>
              of({
                items: [] as UserEventMediaItem[],
                page: 0,
                size: PROFILE_MEDIA_PAGE_SIZE,
                totalElements: 0,
                totalPages: 0,
                hasMore: false,
              })
            ),
            map((eventMedia) => ({ ...bundle, eventMedia }))
          );
        }),
        takeUntilDestroyed(this.destroyRef)
      )
      .subscribe({
        next: ({ profile, created, collab, gallery, eventMedia }) => {
          if (profile) {
            this.user.set(profile);
          } else {
            this.user.set(null);
            const message = profileError || 'Unable to load your profile.';
            this.loadError.set(message);
            this.toast.error(message);
          }

          const createdMeta = normalizePagedEvents(created);
          const collabMeta = normalizePagedEvents(collab);

          this.createdPage.set(0);
          this.createdEvents.set(createdMeta.items);
          this.totalCreatedCount.set(createdMeta.totalElements);
          this.hasMoreCreated.set(createdMeta.hasMore);

          this.collabPage.set(0);
          this.collaboratingEvents.set(collabMeta.items);
          this.totalCollabCount.set(collabMeta.totalElements);
          this.hasMoreCollab.set(collabMeta.hasMore);

          const galleryList = gallery?.items || [];
          const galleryMeta = resolveGalleryPageMeta(gallery, galleryList.length);
          this.galleryPage.set(0);
          this.galleryItems.set(galleryList);
          this.galleryTotalCount.set(galleryMeta.totalElements);
          this.hasMoreGallery.set(galleryMeta.hasMore);

          const eventMediaList = eventMedia?.items || [];
          this.eventMediaPage.set(0);
          this.eventMediaItems.set(eventMediaList);
          this.eventMediaTotalCount.set(
            typeof eventMedia?.totalElements === 'number'
              ? eventMedia.totalElements
              : eventMediaList.length
          );
          this.hasMoreEventMedia.set(Boolean(eventMedia?.hasMore));

          this.loading.set(false);
        },
        error: () => {
          this.loading.set(false);
          this.loadError.set('Failed to load profile.');
          this.toast.error('Failed to load profile.');
        },
      });
  }

  onAvatarSelected(ev: globalThis.Event): void {
    const input = ev.target as HTMLInputElement;
    if (!input.files || input.files.length === 0) return;
    const file = input.files[0];
    input.value = '';
    this.uploadingAvatar.set(true);

    this.userApi
      .uploadProfilePicture(file)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (updated) => {
          this.user.set(updated);
          this.uploadingAvatar.set(false);
          this.toast.success('Profile photo updated.');
        },
        error: (err) => {
          this.uploadingAvatar.set(false);
          this.toast.error(extractErrorMessage(err, 'Failed to upload avatar.'));
        },
      });
  }

  toggleProfileVisibility(): void {
    const u = this.user();
    if (!u || this.savingVisibility()) return;
    const nextPublic = !Boolean(u.isProfilePublic);
    this.savingVisibility.set(true);

    this.userApi
      .updateProfile({ isProfilePublic: nextPublic })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (updated) => {
          this.user.set(updated);
          this.savingVisibility.set(false);
          this.toast.success(
            updated.isProfilePublic ? 'Your profile is now public.' : 'Your profile is now private.'
          );
        },
        error: (err) => {
          this.savingVisibility.set(false);
          this.toast.error(extractErrorMessage(err, 'Failed to update profile visibility.'));
        },
      });
  }

  setActiveTab(tab: ProfileTab): void {
    this.activeTab.set(tab);
    const pane = this.contentScrollPane()?.nativeElement;
    if (pane) {
      pane.scrollTop = 0;
    }
  }

  onFabClicked(): void {
    const tab = this.activeTab();
    if (tab === 'events') {
      this.router.navigate(['/events/create']);
    } else if (tab === 'media') {
      this.galleryUploadOpen.set(true);
    } else {
      this.router.navigate(['/events']);
    }
  }

  loadMoreEvents(): void {
    if (!this.hasMoreVisibleEvents() || this.loadingMoreEvents()) {
      return;
    }

    const fetchCreated = this.hasMoreCreated();
    const fetchCollab = this.showCollaborating() && this.hasMoreCollab();
    if (!fetchCreated && !fetchCollab) return;

    const nextCreatedPage = this.createdPage() + 1;
    const nextCollabPage = this.collabPage() + 1;
    this.loadingMoreEvents.set(true);

    forkJoin({
      created: fetchCreated
        ? this.eventApi.getMyEvents(nextCreatedPage, PROFILE_EVENTS_PAGE_SIZE).pipe(
            map((r) => normalizePagedEvents(r)),
            catchError(() => {
              this.toast.error('Failed to load more events.');
              return of(null);
            })
          )
        : of(null),
      collab: fetchCollab
        ? this.eventApi.getCollaboratingEvents(nextCollabPage, PROFILE_EVENTS_PAGE_SIZE).pipe(
            map((r) => normalizePagedEvents(r)),
            catchError(() => {
              this.toast.error('Failed to load more collaborating events.');
              return of(null);
            })
          )
        : of(null),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(({ created, collab }) => {
        this.loadingMoreEvents.set(false);
        if (created) {
          this.createdPage.set(nextCreatedPage);
          const merged = mergeUniqueEvents(this.createdEvents(), created.items);
          this.createdEvents.set(merged);
          this.totalCreatedCount.set(Math.max(created.totalElements, merged.length));
          this.hasMoreCreated.set(created.hasMore);
        }
        if (collab) {
          this.collabPage.set(nextCollabPage);
          const merged = mergeUniqueEvents(this.collaboratingEvents(), collab.items);
          this.collaboratingEvents.set(merged);
          this.totalCollabCount.set(Math.max(collab.totalElements, merged.length));
          this.hasMoreCollab.set(collab.hasMore);
        }
      });
  }

  loadMoreMedia(): void {
    const userId = this.user()?.id;
    if (!this.hasMoreMedia() || this.loadingMoreMedia()) {
      return;
    }

    const nextGalleryPage = this.galleryPage() + 1;
    const nextEventMediaPage = this.eventMediaPage() + 1;
    this.loadingMoreMedia.set(true);

    forkJoin({
      gallery: this.hasMoreGallery()
        ? this.galleryApi.listGalleryMedia(nextGalleryPage, PROFILE_MEDIA_PAGE_SIZE).pipe(
            catchError(() => {
              this.toast.error('Failed to load more gallery media.');
              return of(null);
            })
          )
        : of(null),
      eventMedia:
        userId && this.hasMoreEventMedia()
          ? this.eventApi.getUserProfileMedia(userId, nextEventMediaPage, PROFILE_MEDIA_PAGE_SIZE).pipe(
              catchError(() => {
                this.toast.error('Failed to load more event media.');
                return of(null);
              })
            )
          : of(null),
    })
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

  onGalleryUploadsFinished(completedCount: number): void {
    if (completedCount <= 0) return;
    this.galleryApi
      .listGalleryMedia(0, PROFILE_MEDIA_PAGE_SIZE)
      .pipe(
        catchError(() => of(null)),
        takeUntilDestroyed(this.destroyRef)
      )
      .subscribe((res) => {
        if (!res) return;
        const merged = mergeUniqueByKey(res.items || [], this.galleryItems(), (m) => m.id);
        this.galleryItems.set(merged);
        const meta = resolveGalleryPageMeta(res, merged.length);
        this.galleryTotalCount.set(meta.totalElements);
        this.hasMoreGallery.set(meta.hasMore || this.hasMoreGallery());
      });
  }

  onDownloadProfileMedia(item: ProfileMediaItem): void {
    this.downloadService
      .downloadFile(item.downloadUrl, item.fileName)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        error: (err) => this.toast.error(extractErrorMessage(err, 'Failed to download media.')),
      });
  }

  onToggleFavoriteProfileMedia(item: ProfileMediaItem): void {
    if (!item.canFavorite) return;
    const nextFavorite = !item.isFavorite;
    this.galleryApi
      .updateGalleryMedia(item.id, { isFavorite: nextFavorite })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (updated) => {
          this.galleryItems.update((items) => items.map((m) => (m.id === updated.id ? updated : m)));
          const currentPreview = this.previewMediaItem();
          if (currentPreview?.source === 'GALLERY' && currentPreview.id === updated.id) {
            this.previewMediaItem.set(
              mapGalleryItemToProfileMedia(
                updated,
                this.galleryApi.getGalleryMediaFile(updated.id),
                this.galleryApi.getGalleryMediaDownloadUrl(updated.id)
              )
            );
          }
          this.toast.success(nextFavorite ? 'Added to favorites' : 'Removed from favorites');
        },
        error: (err) => this.toast.error(extractErrorMessage(err, 'Failed updating favorite status')),
      });
  }

  onMediaUpdatedInModal(updated: MediaItem): void {
    this.galleryItems.update((items) => items.map((m) => (m.id === updated.id ? updated : m)));
    const currentPreview = this.previewMediaItem();
    if (currentPreview?.source === 'GALLERY' && currentPreview.id === updated.id) {
      this.previewMediaItem.set(
        mapGalleryItemToProfileMedia(
          updated,
          this.galleryApi.getGalleryMediaFile(updated.id),
          this.galleryApi.getGalleryMediaDownloadUrl(updated.id)
        )
      );
    }
  }

  requestMediaDeletion(item: ProfileMediaItem): void {
    this.confirmDeleteMedia.set(item);
  }

  requestPreviewMediaDeletion(): void {
    const active = this.previewMediaItem();
    if (active) {
      this.confirmDeleteMedia.set(active);
    }
  }

  confirmMediaDeletion(): void {
    const target = this.confirmDeleteMedia();
    this.confirmDeleteMedia.set(null);
    if (!target) return;

    if (target.source === 'EVENT' && target.eventId) {
      const eventId = target.eventId;
      const mediaId = target.mediaId;
      const wasVideo = isProfileVideoMedia(target.mediaType, target.mimeType, target.fileName);

      this.eventApi
        .deleteEventMedia(eventId, mediaId)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: () => {
            this.previewMediaItem.set(null);
            this.eventMediaItems.update((list) =>
              list.filter((e) => !((e.mediaId || e.id) === mediaId && e.eventId === eventId))
            );
            this.eventMediaTotalCount.update((n) => Math.max(0, n - 1));
            this.createdEvents.update((list) =>
              list.map((ev) => {
                if (ev.id !== eventId) return ev;
                return {
                  ...ev,
                  mediaCount: Math.max(0, (ev.mediaCount ?? 1) - 1),
                  photoCount: wasVideo ? ev.photoCount : Math.max(0, (ev.photoCount ?? 1) - 1),
                  videoCount: wasVideo ? Math.max(0, (ev.videoCount ?? 1) - 1) : ev.videoCount,
                };
              })
            );
            this.toast.success('Event media removed.');
          },
          error: (err) => this.handleMediaDeleteError(err),
        });
      return;
    }

    this.galleryApi
      .deleteGalleryMedia(target.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.previewMediaItem.set(null);
          this.galleryItems.update((items) => items.filter((m) => m.id !== target.id));
          this.galleryTotalCount.update((n) => Math.max(0, n - 1));
          this.toast.success('Moved item to Trash.');
        },
        error: (err) => this.handleMediaDeleteError(err),
      });
  }

  private handleMediaDeleteError(err: unknown): void {
    const purgeErr = isNightlyPurgeWindowError(err);
    if (purgeErr) {
      this.purgeNotice.set({
        open: true,
        message: purgeErr.message,
        resumesAt: purgeErr.resumesAt,
      });
      return;
    }
    this.toast.error(extractErrorMessage(err, 'Failed to delete media.'));
  }

  isEventOwner(ev: Event): boolean {
    const u = this.user();
    return Boolean(u?.id && ev.ownerUserId === u.id) || ev.accessStatus === 'OWNER';
  }

  toggleEventMenu(eventId: string): void {
    this.menuOpenForEventId.update((curr) => (curr === eventId ? null : eventId));
  }

  openEvent(ev: Event): void {
    this.menuOpenForEventId.set(null);
    this.router.navigate(['/events', ev.id]);
  }

  shareEvent(ev: Event): void {
    this.menuOpenForEventId.set(null);
    this.shareEventTarget.set(ev);
  }

  openEventQr(ev: Event): void {
    this.menuOpenForEventId.set(null);
    this.qrEventTarget.set(ev);
  }

  requestEventDelete(ev: Event, permanent = false): void {
    this.menuOpenForEventId.set(null);
    this.confirmDeleteEvent.set({ event: ev, permanent });
  }

  confirmEventDeletion(): void {
    const target = this.confirmDeleteEvent();
    this.confirmDeleteEvent.set(null);
    if (!target) return;

    const { event, permanent } = target;
    const req$ = permanent
      ? this.eventApi.permanentlyDeleteEvent(event.id)
      : this.eventApi.deleteEvent(event.id);

    req$.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.createdEvents.update((list) => list.filter((e) => e.id !== event.id));
        this.collaboratingEvents.update((list) => list.filter((e) => e.id !== event.id));
        this.eventMediaItems.update((list) => list.filter((m) => m.eventId !== event.id));
        this.totalCreatedCount.update((n) => Math.max(0, n - 1));
        this.toast.success(
          permanent
            ? `"${event.title}" permanently deleted`
            : `"${event.title}" moved to Deleted Events (recoverable until 11:55 PM IST)`
        );
      },
      error: (err) => {
        const purgeErr = isNightlyPurgeWindowError(err);
        if (purgeErr) {
          this.purgeNotice.set({
            open: true,
            message: purgeErr.message,
            resumesAt: purgeErr.resumesAt,
            retryPermanentEvent: event,
          });
          return;
        }
        this.toast.error(extractErrorMessage(err, 'Failed deleting event'));
      },
    });
  }

  buildEventShareUrl(ev: Event): string {
    const id = ev.id || ev.eventId;
    if (this.isBrowser) {
      return `${window.location.origin}/events/${id}`;
    }
    return `/events/${id}`;
  }
}
