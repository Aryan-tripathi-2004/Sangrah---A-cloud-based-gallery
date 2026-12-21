import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject, PLATFORM_ID } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { Observable } from 'rxjs';
import {
  ChunkUploadInitPayload,
  ChunkUploadSessionResponse,
  GalleryCountsResponse,
  GalleryMediaListResponse,
  MediaItem,
  PaginatedResponse,
  QuotaResponse,
  StorageUsage,
  TimelineResponse,
} from '../models/api.models';
import { API_BASE_URL } from '../../config/api.tokens';
import { AuthService } from '../../auth/auth.service';

export interface GalleryListFilterOptions {
  type?: 'IMAGE' | 'VIDEO' | string;
  favoritesOnly?: boolean;
  trashed?: boolean;
  startDate?: Date | string;
  endDate?: Date | string;
  sort?: 'newest' | 'oldest' | string;
}

@Injectable({ providedIn: 'root' })
export class GalleryApiService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${inject(API_BASE_URL)}/api/v1`;
  private readonly platformId = inject(PLATFORM_ID);
  private readonly authService = inject(AuthService);

  private getTokenFromStorage(): string | null {
    if (!isPlatformBrowser(this.platformId)) {
      return null;
    }
    return this.authService.getToken();
  }

  uploadGalleryMedia(file: File): Observable<MediaItem> {
    const formData = new FormData();
    formData.append('file', file);
    return this.http.post<MediaItem>(`${this.baseUrl}/gallery/upload`, formData);
  }

  initChunkedUpload(payload: ChunkUploadInitPayload): Observable<ChunkUploadSessionResponse> {
    return this.http.post<ChunkUploadSessionResponse>(`${this.baseUrl}/gallery/uploads/init`, payload);
  }

  completeChunkedUpload(sessionId: string): Observable<MediaItem> {
    return this.http.post<MediaItem>(`${this.baseUrl}/gallery/uploads/${sessionId}/complete`, {});
  }

  getGalleryCounts(): Observable<GalleryCountsResponse> {
    return this.http.get<GalleryCountsResponse>(`${this.baseUrl}/gallery/counts`);
  }

  getGalleryQuota(): Observable<QuotaResponse> {
    return this.http.get<QuotaResponse>(`${this.baseUrl}/gallery/quota`);
  }

  listGalleryMedia(page = 0, size = 50, options: GalleryListFilterOptions = {}): Observable<GalleryMediaListResponse> {
    let params = new HttpParams()
      .set('page', page.toString())
      .set('size', size.toString())
      .set('sort', options.sort || 'newest');
    if (options.type) params = params.set('type', options.type);
    if (options.favoritesOnly !== undefined) params = params.set('favoritesOnly', String(options.favoritesOnly));
    if (options.trashed !== undefined) params = params.set('trashed', String(options.trashed));
    if (options.startDate) {
      const iso = options.startDate instanceof Date ? options.startDate.toISOString() : options.startDate;
      params = params.set('startDate', iso);
    }
    if (options.endDate) {
      const iso = options.endDate instanceof Date ? options.endDate.toISOString() : options.endDate;
      params = params.set('endDate', iso);
    }
    return this.http.get<GalleryMediaListResponse>(`${this.baseUrl}/gallery/media`, { params });
  }

  getGalleryMedia(mediaId: string): Observable<MediaItem> {
    return this.http.get<MediaItem>(`${this.baseUrl}/gallery/media/${mediaId}`);
  }

  updateGalleryMedia(
    mediaId: string,
    payload: { isFavorite?: boolean; description?: string; tags?: string[] }
  ): Observable<MediaItem> {
    return this.http.patch<MediaItem>(`${this.baseUrl}/gallery/media/${mediaId}`, payload);
  }

  deleteGalleryMedia(mediaId: string): Observable<{ message: string; mediaId: string }> {
    return this.http.delete<{ message: string; mediaId: string }>(`${this.baseUrl}/gallery/media/${mediaId}`);
  }

  restoreGalleryMedia(mediaId: string): Observable<{ message: string; mediaId: string }> {
    return this.http.post<{ message: string; mediaId: string }>(`${this.baseUrl}/gallery/media/${mediaId}/restore`, {});
  }

  permanentlyDeleteGalleryMedia(mediaId: string): Observable<{ message: string; mediaId: string }> {
    return this.http.delete<{ message: string; mediaId: string }>(`${this.baseUrl}/gallery/media/${mediaId}/permanent`);
  }

  shareToEvent(mediaId: string, eventId: string): Observable<{ eventId: string; mediaId: string; status: string; message?: string }> {
    return this.http.post<{ eventId: string; mediaId: string; status: string; message?: string }>(
      `${this.baseUrl}/gallery/media/${mediaId}/share-to-event`,
      { eventId }
    );
  }

  bulkFavorite(mediaIds: string[], isFavorite: boolean): Observable<{ updatedCount?: number; message?: string }> {
    return this.http.post<{ updatedCount?: number; message?: string }>(
      `${this.baseUrl}/gallery/media/bulk/favorite`,
      { mediaIds, isFavorite }
    );
  }

  bulkDelete(mediaIds: string[]): Observable<{ updatedCount?: number; message?: string }> {
    return this.http.post<{ updatedCount?: number; message?: string }>(
      `${this.baseUrl}/gallery/media/bulk/delete`,
      { mediaIds }
    );
  }

  bulkRestore(mediaIds: string[]): Observable<{ updatedCount?: number; message?: string }> {
    return this.http.post<{ updatedCount?: number; message?: string }>(
      `${this.baseUrl}/gallery/media/bulk/restore`,
      { mediaIds }
    );
  }

  bulkPermanentDelete(mediaIds: string[]): Observable<{ updatedCount?: number; message?: string }> {
    return this.http.post<{ updatedCount?: number; message?: string }>(
      `${this.baseUrl}/gallery/media/bulk/permanent`,
      { mediaIds }
    );
  }

  bulkDownloadZip(mediaIds: string[]): Observable<Blob> {
    return this.http.post(`${this.baseUrl}/gallery/media/bulk/download`, { mediaIds }, { responseType: 'blob' });
  }

  getGalleryMediaFile(mediaId: string): string {
    const token = this.getTokenFromStorage();
    const url = `${this.baseUrl}/gallery/media/${mediaId}?raw=true`;
    return token ? `${url}&token=${encodeURIComponent(token)}` : url;
  }

  getGalleryMediaDownloadUrl(mediaId: string): string {
    return `${this.baseUrl}/gallery/media/${mediaId}?raw=true`;
  }

  getMediaFileUrl(mediaId: string): string {
    const token = this.getTokenFromStorage();
    const url = `${this.baseUrl}/media/${mediaId}?raw=true`;
    return token ? `${url}&token=${encodeURIComponent(token)}` : url;
  }

  getAvatarUrl(avatarUrlOrMediaId?: string | null): string | null {
    if (!avatarUrlOrMediaId) return null;
    let url = avatarUrlOrMediaId.trim();
    if (!url) return null;

    if (url.startsWith('/api/v1/media/')) {
      const mediaId = url.substring('/api/v1/media/'.length);
      return this.getMediaFileUrl(mediaId);
    }
    if (url.startsWith('/media/')) {
      const mediaId = url.substring('/media/'.length);
      return this.getMediaFileUrl(mediaId);
    }
    if (url.startsWith('/api/v1/')) {
      url = `${this.baseUrl.replace(/\/api\/v1$/, '')}${url}`;
    } else if (!url.startsWith('http://') && !url.startsWith('https://')) {
      return this.getMediaFileUrl(url);
    }

    const token = this.getTokenFromStorage();
    if (token && !url.includes('token=')) {
      const sep = url.includes('?') ? '&' : '?';
      return `${url}${sep}token=${encodeURIComponent(token)}`;
    }
    return url;
  }

  getStorageUsageGallery(): Observable<StorageUsage> {
    return this.http.get<StorageUsage>(`${this.baseUrl}/gallery/usage`);
  }

  getGalleryTimeline(
    groupBy: 'DAILY' | 'MONTHLY' | 'YEARLY' = 'DAILY',
    page = 0,
    size = 10,
    options: { type?: 'IMAGE' | 'VIDEO' | string; favoritesOnly?: boolean } = {}
  ): Observable<TimelineResponse> {
    let params = new HttpParams()
      .set('groupBy', groupBy)
      .set('page', page)
      .set('size', size);
    if (options.type) params = params.set('type', options.type);
    if (options.favoritesOnly !== undefined) params = params.set('favoritesOnly', String(options.favoritesOnly));
    return this.http.get<TimelineResponse>(`${this.baseUrl}/gallery/timeline`, { params });
  }

  getTimelineGroupItems(
    groupBy: 'DAILY' | 'MONTHLY' | 'YEARLY',
    groupDate: string,
    page = 0,
    size = 50,
    options: { type?: 'IMAGE' | 'VIDEO' | string; favoritesOnly?: boolean } = {}
  ): Observable<PaginatedResponse<MediaItem>> {
    let params = new HttpParams()
      .set('groupBy', groupBy)
      .set('groupDate', groupDate)
      .set('page', page)
      .set('size', size);
    if (options.type) params = params.set('type', options.type);
    if (options.favoritesOnly !== undefined) params = params.set('favoritesOnly', String(options.favoritesOnly));
    return this.http.get<PaginatedResponse<MediaItem>>(`${this.baseUrl}/gallery/timeline/items`, { params });
  }

  /**
   * @deprecated Use getStorageUsageGallery() instead
   */
  getStorageUsage(): Observable<StorageUsage> {
    return this.getStorageUsageGallery();
  }
}
