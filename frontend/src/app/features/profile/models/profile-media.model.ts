import {
  Event,
  GalleryMediaListResponse,
  MediaItem,
  PagedResponse,
  UserEventMediaItem,
} from '../../../core/api/models/api.models';

export type ProfileMediaSource = 'GALLERY' | 'EVENT';

export interface ProfileMediaItem {
  readonly key: string;
  readonly source: ProfileMediaSource;
  readonly id: string;
  readonly mediaId: string;
  readonly fileName: string;
  readonly mimeType: string;
  readonly mediaType: 'IMAGE' | 'VIDEO' | string;
  readonly sizeBytes: number;
  readonly uploadedAt: string;
  readonly streamUrl: string;
  readonly downloadUrl: string;
  readonly isFavorite: boolean;
  readonly canFavorite: boolean;
  readonly eventId?: string;
  readonly eventTitle?: string;
  readonly eventVisibility?: 'PUBLIC' | 'PROTECTED' | 'PRIVATE' | string;
  readonly modalMediaItem: MediaItem;
}

export function isProfileVideoMedia(
  mediaType: string | undefined,
  mimeType: string | undefined,
  fileName: string | undefined
): boolean {
  if ((mediaType || '').toUpperCase() === 'VIDEO') return true;
  if ((mimeType || '').toLowerCase().startsWith('video/')) return true;
  return /\.(mp4|webm|mov|ogg|m4v|mkv|avi)$/i.test(fileName || '');
}

export function mapGalleryItemToProfileMedia(
  item: MediaItem,
  streamUrl: string,
  downloadUrl: string
): ProfileMediaItem {
  const isVideo = isProfileVideoMedia(item.type, item.mimeType, item.originalFileName);
  return {
    key: `GALLERY:${item.id}`,
    source: 'GALLERY',
    id: item.id,
    mediaId: item.id,
    fileName: item.originalFileName || 'Untitled Media',
    mimeType: item.mimeType || (isVideo ? 'video/mp4' : 'image/jpeg'),
    mediaType: isVideo ? 'VIDEO' : 'IMAGE',
    sizeBytes: item.sizeBytes ?? 0,
    uploadedAt: item.uploadedAt || '',
    streamUrl,
    downloadUrl,
    isFavorite: Boolean(item.isFavorite),
    canFavorite: true,
    modalMediaItem: item,
  };
}

export function mapUserEventMediaToProfileMedia(
  item: UserEventMediaItem,
  streamUrl: string,
  downloadUrl: string
): ProfileMediaItem {
  const mediaId = item.mediaId || item.id;
  const isVideo = isProfileVideoMedia(item.mediaType, item.mimeType, item.fileName);
  const resolvedType = isVideo ? 'VIDEO' : 'IMAGE';
  return {
    key: `EVENT:${item.eventId}:${mediaId}`,
    source: 'EVENT',
    id: mediaId,
    mediaId,
    fileName: item.fileName || 'Event Media',
    mimeType: item.mimeType || (isVideo ? 'video/mp4' : 'image/jpeg'),
    mediaType: resolvedType,
    sizeBytes: item.sizeBytes ?? 0,
    uploadedAt: item.uploadedAt || '',
    streamUrl,
    downloadUrl,
    isFavorite: false,
    canFavorite: false,
    eventId: item.eventId,
    eventTitle: item.eventTitle,
    eventVisibility: (item.eventVisibility || 'PUBLIC').toUpperCase(),
    modalMediaItem: {
      id: mediaId,
      originalFileName: item.fileName || 'Event Media',
      mimeType: item.mimeType || (isVideo ? 'video/mp4' : 'image/jpeg'),
      sizeBytes: item.sizeBytes ?? 0,
      type: resolvedType,
      checksumSha256: '',
      metadata: {},
      uploadedAt: item.uploadedAt || '',
      visibilityStatus: item.eventVisibility,
      isFavorite: false,
    },
  };
}

export function mergeProfileMediaChronologically(
  galleryItems: readonly ProfileMediaItem[],
  eventItems: readonly ProfileMediaItem[]
): ProfileMediaItem[] {
  const seen = new Set<string>();
  const combined: ProfileMediaItem[] = [];

  for (const item of galleryItems) {
    if (!seen.has(item.key)) {
      seen.add(item.key);
      combined.push(item);
    }
  }
  for (const item of eventItems) {
    if (!seen.has(item.key)) {
      seen.add(item.key);
      combined.push(item);
    }
  }

  return combined.sort((a, b) => parseTimeMs(b.uploadedAt) - parseTimeMs(a.uploadedAt));
}

export interface NormalizedEventPage {
  readonly items: Event[];
  readonly totalElements: number;
  readonly hasMore: boolean;
}

export function normalizePagedEvents(
  response: PagedResponse<Event> | Event[] | null | undefined
): NormalizedEventPage {
  if (!response) {
    return { items: [], totalElements: 0, hasMore: false };
  }
  if (Array.isArray(response)) {
    const normalized = response.map((e) => ({ ...e, id: e.id || e.eventId || '' }));
    return { items: normalized, totalElements: normalized.length, hasMore: false };
  }

  const rawContent = Array.isArray(response.content) ? response.content : [];
  const items = rawContent.map((e) => ({ ...e, id: e.id || e.eventId || '' }));
  const totalElements =
    typeof response.totalElements === 'number'
      ? response.totalElements
      : typeof response.page?.totalElements === 'number'
        ? response.page.totalElements
        : items.length;

  let hasMore = false;
  if (typeof response.hasNext === 'boolean') {
    hasMore = response.hasNext;
  } else if (typeof response.last === 'boolean') {
    hasMore = !response.last;
  } else if (
    typeof response.number === 'number' &&
    typeof response.totalPages === 'number'
  ) {
    hasMore = response.number + 1 < response.totalPages;
  } else if (
    typeof response.page?.number === 'number' &&
    typeof response.page?.totalPages === 'number'
  ) {
    hasMore = response.page.number + 1 < response.page.totalPages;
  } else {
    hasMore = items.length < totalElements;
  }

  return { items, totalElements, hasMore };
}

export function mergeUniqueByKey<T>(
  existing: readonly T[],
  incoming: readonly T[],
  getKey: (item: T) => string
): T[] {
  const seen = new Set<string>();
  const merged: T[] = [];
  for (const item of existing) {
    const key = getKey(item);
    if (!key || !seen.has(key)) {
      if (key) seen.add(key);
      merged.push(item);
    }
  }
  for (const item of incoming) {
    const key = getKey(item);
    if (!key || !seen.has(key)) {
      if (key) seen.add(key);
      merged.push(item);
    }
  }
  return merged;
}

export function mergeUniqueEvents(
  existing: readonly Event[],
  incoming: readonly Event[]
): Event[] {
  return mergeUniqueByKey(
    [...existing, ...incoming].map((ev) => ({ ...ev, id: ev.id || ev.eventId || '' })),
    [],
    (ev) => ev.id || ev.eventId || ''
  );
}

export function resolveGalleryPageMeta(
  response: GalleryMediaListResponse | null | undefined,
  loadedCount: number
): { totalElements: number; hasMore: boolean } {
  const totalElements =
    typeof response?.totalElements === 'number'
      ? response.totalElements
      : typeof response?.count === 'number'
        ? Math.max(response.count, loadedCount)
        : loadedCount;

  const hasMore =
    typeof response?.hasNext === 'boolean'
      ? response.hasNext
      : typeof response?.totalPages === 'number' && typeof response?.page === 'number'
        ? response.page + 1 < response.totalPages
        : typeof response?.totalElements === 'number'
          ? loadedCount < response.totalElements
          : false;

  return { totalElements, hasMore };
}

function parseTimeMs(iso: string): number {
  if (!iso) return 0;
  const ms = Date.parse(iso);
  return Number.isNaN(ms) ? 0 : ms;
}
