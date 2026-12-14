import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject, PLATFORM_ID } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { Observable, throwError } from 'rxjs';
import { map, catchError } from 'rxjs/operators';
import {
  Event,
  UpdateEventPayload,
  Gallery,
  EventMediaUploadResponse,
  EventCollaborator,
  AddCollaboratorPayload,
  UpdateCollaboratorPermissionsPayload,
  AccessRequestResponse,
  AccessRequestsResponse,
  AccessStatusResponse,
  EventPolicies,
  EventParticipant,
  EventParticipantsResponse,
  EventActivityItem,
  PagedResponse,
  EventMediaPayloadItem,
  EventMediaListResponse,
  UserEventMediaListResponse,
  RequestsSummary,
  PendingAccessRequestItem,
  PendingMediaUploaderGroup,
  ProcessedRequestItem,
  ChunkUploadInitPayload,
  ChunkUploadSessionResponse,
} from '../models/api.models';
import { API_BASE_URL } from '../../config/api.tokens';
import { AuthService } from '../../auth/auth.service';

export interface EventListQueryOptions {
  scope?: 'GLOBAL' | 'MY_EVENTS' | 'COLLABORATING' | 'DELETED' | 'PENDING_REQUESTS' | string;
  visibility?: 'PUBLIC' | 'PROTECTED' | 'PRIVATE' | string;
  accessStatus?: 'PENDING' | 'APPROVED' | string;
  search?: string;
  sort?: 'newest' | 'oldest' | string;
  page?: number;
  size?: number;
}

@Injectable({ providedIn: 'root' })
export class EventApiService {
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

  getEvents(options: EventListQueryOptions = {}): Observable<PagedResponse<Event> | Event[]> {
    let params = new HttpParams().set('scope', options.scope || 'GLOBAL');
    if (options.visibility) params = params.set('visibility', options.visibility);
    if (options.accessStatus) params = params.set('accessStatus', options.accessStatus);
    if (options.search) params = params.set('search', options.search);
    if (options.sort) params = params.set('sort', options.sort);
    if (options.page !== undefined) params = params.set('page', options.page);
    if (options.size !== undefined) params = params.set('size', options.size);
    return this.http.get<PagedResponse<Event> | Event[]>(`${this.baseUrl}/events`, { params });
  }

  getGlobalEvents(visibility?: string, page?: number, size?: number): Observable<PagedResponse<Event> | Event[]> {
    return this.getEvents({ scope: 'GLOBAL', visibility, page, size });
  }

  getPublicEvents(): Observable<PagedResponse<Event> | Event[]> {
    return this.http.get<PagedResponse<Event> | Event[]>(`${this.baseUrl}/events?scope=GLOBAL&visibility=PUBLIC`);
  }

  getMyEvents(page?: number, size?: number): Observable<PagedResponse<Event> | Event[]> {
    return this.getEvents({ scope: 'MY_EVENTS', page, size });
  }

  getCollaboratingEvents(page?: number, size?: number): Observable<PagedResponse<Event> | Event[]> {
    return this.getEvents({ scope: 'COLLABORATING', page, size });
  }

  getDeletedEvents(page?: number, size?: number): Observable<PagedResponse<Event> | Event[]> {
    return this.getEvents({ scope: 'DELETED', page, size });
  }

  getPublicProfileEvents(
    targetUserId: string,
    page = 0,
    size = 20
  ): Observable<PagedResponse<Event> | Event[]> {
    const params = new HttpParams()
      .set('page', page.toString())
      .set('size', size.toString());
    return this.http.get<PagedResponse<Event> | Event[]>(
      `${this.baseUrl}/events/public/user/${encodeURIComponent(targetUserId)}`,
      { params }
    );
  }

  getUserProfileMedia(targetUserId: string, page = 0, size = 60): Observable<UserEventMediaListResponse> {
    const params = new HttpParams().set('page', page.toString()).set('size', size.toString());
    return this.http.get<UserEventMediaListResponse>(
      `${this.baseUrl}/events/user/${encodeURIComponent(targetUserId)}/media`,
      { params }
    );
  }

  getEventById(eventId: string): Observable<Event> {
    return this.http.get<Event>(`${this.baseUrl}/events/${eventId}`);
  }

  createEvent(payloadOrFormData: FormData | Partial<Event>, coverMediaFile?: File): Observable<Event & { id: string }> {
    let body: FormData;
    if (payloadOrFormData instanceof FormData) {
      body = payloadOrFormData;
    } else {
      const formData = new FormData();
      formData.append(
        'eventDetails',
        new Blob([JSON.stringify(payloadOrFormData)], { type: 'application/json' })
      );
      if (coverMediaFile) {
        formData.append('coverMedia', coverMediaFile);
      }
      body = formData;
    }

    return this.http.post<Event & { id?: string; eventId?: string }>(`${this.baseUrl}/events`, body).pipe(
      map(response => ({ ...response, id: response.eventId || response.id || '' })),
      catchError(error => {
        console.error('Create event failed:', error);
        return throwError(() => error);
      })
    );
  }

  updateEvent(eventId: string, eventData: UpdateEventPayload, coverMediaFile?: File): Observable<Event> {
    const formData = new FormData();
    formData.append(
      'eventDetails',
      new Blob([JSON.stringify(eventData)], { type: 'application/json' })
    );
    if (coverMediaFile) {
      formData.append('coverMedia', coverMediaFile);
    }
    return this.http.put<Event>(`${this.baseUrl}/events/${eventId}`, formData);
  }

  deleteEvent(eventId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/events/${eventId}`);
  }

  restoreEvent(eventId: string): Observable<Event> {
    return this.http.post<Event>(`${this.baseUrl}/events/${eventId}/restore`, {});
  }

  permanentlyDeleteEvent(eventId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/events/${eventId}/permanent`);
  }

  getEventActivity(eventId: string, page = 0, size = 30): Observable<PagedResponse<EventActivityItem> | EventActivityItem[]> {
    const params = new HttpParams().set('page', page.toString()).set('size', size.toString());
    return this.http.get<PagedResponse<EventActivityItem> | EventActivityItem[]>(
      `${this.baseUrl}/events/${eventId}/activity`,
      { params }
    );
  }

  getEventMedia(
    eventId: string,
    page?: number,
    size?: number,
    view?: string
  ): Observable<EventMediaListResponse | EventMediaPayloadItem[]> {
    let params = new HttpParams();
    if (page !== undefined) params = params.set('page', page);
    if (size !== undefined) params = params.set('size', size);
    if (view !== undefined) params = params.set('view', view);
    return this.http.get<EventMediaListResponse | EventMediaPayloadItem[]>(
      `${this.baseUrl}/events/${eventId}/media`,
      { params }
    );
  }

  uploadEventMedia(eventId: string, file: File): Observable<EventMediaUploadResponse> {
    const formData = new FormData();
    formData.append('file', file);
    return this.http.post<EventMediaUploadResponse>(`${this.baseUrl}/events/${eventId}/media`, formData);
  }

  initEventChunkedUpload(eventId: string, payload: ChunkUploadInitPayload): Observable<ChunkUploadSessionResponse> {
    return this.http.post<ChunkUploadSessionResponse>(`${this.baseUrl}/events/${eventId}/media/uploads/init`, payload);
  }

  completeEventChunkedUpload(eventId: string, sessionId: string): Observable<EventMediaUploadResponse> {
    return this.http.post<EventMediaUploadResponse>(
      `${this.baseUrl}/events/${eventId}/media/uploads/${sessionId}/complete`,
      {}
    );
  }

  updateEventMediaStatus(
    eventId: string,
    mediaId: string,
    status: 'APPROVED' | 'REJECTED',
    reason?: string
  ): Observable<{ status: string; reason?: string }> {
    const payload = status === 'REJECTED' ? { status, reason } : { status };
    return this.http.patch<{ status: string; reason?: string }>(
      `${this.baseUrl}/events/${eventId}/media/${mediaId}/status`,
      payload
    );
  }

  bulkModerateMedia(
    eventId: string,
    mediaIds: string[],
    status: 'APPROVED' | 'REJECTED',
    reason?: string
  ): Observable<{ updatedCount?: number; message?: string }> {
    const payload = status === 'REJECTED' ? { mediaIds, status, reason } : { mediaIds, status };
    return this.http.post<{ updatedCount?: number; message?: string }>(
      `${this.baseUrl}/events/${eventId}/media/moderation/bulk`,
      payload
    );
  }

  deleteEventMedia(eventId: string, mediaId: string): Observable<{ message: string }> {
    return this.http.delete<{ message: string }>(`${this.baseUrl}/events/${eventId}/media/${mediaId}`);
  }

  bulkDeleteEventMedia(
    eventId: string,
    mediaIds: string[]
  ): Observable<{ deletedCount?: number; deletedMediaIds?: string[]; message?: string }> {
    return this.http.post<{ deletedCount?: number; deletedMediaIds?: string[]; message?: string }>(
      `${this.baseUrl}/events/${eventId}/media/bulk/delete`,
      { mediaIds }
    );
  }

  bulkDownloadEventMediaZip(eventId: string, mediaIds: string[]): Observable<Blob> {
    return this.http.post(
      `${this.baseUrl}/events/${eventId}/media/bulk/download`,
      { mediaIds },
      { responseType: 'blob' }
    );
  }

  getMediaFileUrl(mediaId: string): string {
    const token = this.getTokenFromStorage();
    const url = `${this.baseUrl}/media/${mediaId}?raw=true`;
    return token ? `${url}&token=${encodeURIComponent(token)}` : url;
  }

  getEventMediaFile(eventId: string, mediaId: string): string {
    const token = this.getTokenFromStorage();
    const url = `${this.baseUrl}/events/${eventId}/media/${mediaId}`;
    return token ? `${url}?token=${encodeURIComponent(token)}` : url;
  }

  getEventMediaFileUrl(eventId: string, mediaId: string): string {
    const token = this.getTokenFromStorage();
    const url = `${this.baseUrl}/events/${eventId}/media/${mediaId}`;
    return token ? `${url}?token=${encodeURIComponent(token)}` : url;
  }

  getEventMediaDownloadUrl(eventId: string, mediaId: string): string {
    return `${this.baseUrl}/events/${eventId}/media/${mediaId}`;
  }

  getEventParticipants(
    eventId: string,
    page?: number,
    size?: number
  ): Observable<EventParticipantsResponse | EventParticipant[]> {
    let params = new HttpParams();
    if (page !== undefined) params = params.set('page', page);
    if (size !== undefined) params = params.set('size', size);
    return this.http.get<EventParticipantsResponse | EventParticipant[]>(
      `${this.baseUrl}/events/${eventId}/participants`,
      { params }
    );
  }

  promoteParticipant(eventId: string, participantUserId: string): Observable<EventCollaborator> {
    return this.http.post<EventCollaborator>(
      `${this.baseUrl}/events/${eventId}/participants/${participantUserId}/promote`,
      {}
    );
  }

  removeParticipant(eventId: string, participantUserId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/events/${eventId}/participants/${participantUserId}`);
  }

  getRequestsSummary(): Observable<RequestsSummary> {
    return this.http.get<RequestsSummary>(`${this.baseUrl}/events/requests/summary`);
  }

  getAccessRequestsFeed(eventId?: string): Observable<PendingAccessRequestItem[]> {
    let params = new HttpParams();
    if (eventId) params = params.set('eventId', eventId);
    return this.http.get<PendingAccessRequestItem[]>(`${this.baseUrl}/events/requests/access`, { params });
  }

  getMediaRequestsFeed(eventId?: string): Observable<PendingMediaUploaderGroup[]> {
    let params = new HttpParams();
    if (eventId) params = params.set('eventId', eventId);
    return this.http.get<PendingMediaUploaderGroup[]>(`${this.baseUrl}/events/requests/media`, { params });
  }

  getProcessedRequests(kind: 'ALL' | 'ACCESS' | 'MEDIA' = 'ALL'): Observable<ProcessedRequestItem[]> {
    const params = new HttpParams().set('kind', kind);
    return this.http.get<ProcessedRequestItem[]>(`${this.baseUrl}/events/requests/processed`, { params });
  }

  getPendingAccessRequests(): Observable<PagedResponse<Event> | Event[]> {
    return this.http.get<PagedResponse<Event> | Event[]>(`${this.baseUrl}/events?scope=PENDING_REQUESTS`);
  }

  getEventAccessRequestsPage(
    eventId: string,
    page = 0,
    size = 50,
    status?: 'PENDING' | 'APPROVED' | 'ALL'
  ): Observable<AccessRequestsResponse> {
    let params = new HttpParams().set('page', String(page)).set('size', String(size));
    if (status) {
      params = params.set('status', status);
    }
    return this.http.get<AccessRequestsResponse | AccessRequestResponse[]>(
      `${this.baseUrl}/events/${eventId}/access-requests`,
      { params }
    ).pipe(
      map((response) => {
        if (Array.isArray(response)) {
          const pendingCount = response.filter((r) => (r.status || '').toUpperCase() === 'PENDING').length;
          const approvedCount = response.filter((r) => (r.status || '').toUpperCase() === 'APPROVED').length;
          return {
            eventId,
            requests: response,
            page: 0,
            size: response.length,
            totalElements: response.length,
            totalPages: 1,
            hasMore: false,
            pendingCount,
            approvedCount,
          };
        }
        const requests = response?.requests ?? [];
        return {
          eventId: response?.eventId ?? eventId,
          requests,
          page: response?.page ?? page,
          size: response?.size ?? size,
          totalElements: response?.totalElements ?? requests.length,
          totalPages: response?.totalPages ?? 1,
          hasMore: response?.hasMore ?? false,
          pendingCount: response?.pendingCount,
          approvedCount: response?.approvedCount,
        };
      })
    );
  }

  getEventAccessRequests(eventId: string, page = 0, size = 50): Observable<AccessRequestResponse[]> {
    return this.getEventAccessRequestsPage(eventId, page, size).pipe(
      map((response) => response.requests)
    );
  }

  listAccessRequests(eventId: string, page = 0, size = 50): Observable<AccessRequestResponse[]> {
    return this.getEventAccessRequests(eventId, page, size);
  }

  updateAccessRequestStatus(
    eventId: string,
    requestId: string,
    status: 'APPROVED' | 'REJECTED' | 'REVOKED',
    details?: { approvalDuration?: string; accessExpiresAt?: string; reason?: string }
  ): Observable<AccessRequestResponse> {
    const payload = { status, ...details };
    return this.http.patch<AccessRequestResponse>(
      `${this.baseUrl}/events/${eventId}/access-requests/${requestId}/status`,
      payload
    );
  }

  requestEventAccess(eventId: string, message?: string): Observable<AccessRequestResponse> {
    const payload = message ? { message } : {};
    return this.http.post<AccessRequestResponse>(`${this.baseUrl}/events/${eventId}/access-requests`, payload);
  }

  getAccessStatus(eventId: string): Observable<AccessStatusResponse> {
    return this.http.get<AccessStatusResponse>(`${this.baseUrl}/events/${eventId}/access-requests/access-status`);
  }

  reRequestAccess(eventId: string, message?: string): Observable<AccessRequestResponse> {
    const payload = message ? { message } : {};
    return this.http.patch<AccessRequestResponse>(`${this.baseUrl}/events/${eventId}/access-requests/re-request`, payload);
  }

  getEventCollaborators(eventId: string): Observable<EventCollaborator[]> {
    return this.http.get<EventCollaborator[]>(`${this.baseUrl}/events/${eventId}/collaborators`);
  }

  addEventCollaborator(eventId: string, payload: AddCollaboratorPayload | Partial<EventCollaborator>): Observable<EventCollaborator> {
    return this.http.post<EventCollaborator>(`${this.baseUrl}/events/${eventId}/collaborators`, payload);
  }

  removeEventCollaborator(eventId: string, userId: string): Observable<{ message: string }> {
    return this.http.delete<{ message: string }>(`${this.baseUrl}/events/${eventId}/collaborators/${userId}`);
  }

  updateCollaboratorPermissions(
    eventId: string,
    userId: string,
    payload: UpdateCollaboratorPermissionsPayload | Partial<EventCollaborator>
  ): Observable<EventCollaborator> {
    return this.http.patch<EventCollaborator>(`${this.baseUrl}/events/${eventId}/collaborators/${userId}`, payload);
  }

  getEventPolicies(eventId: string): Observable<EventPolicies> {
    return this.http.get<EventPolicies>(`${this.baseUrl}/events/${eventId}/policies`);
  }

  updateEventPolicies(eventId: string, payload: Partial<EventPolicies>): Observable<EventPolicies> {
    return this.http.patch<EventPolicies>(`${this.baseUrl}/events/${eventId}/policies`, payload);
  }
}
