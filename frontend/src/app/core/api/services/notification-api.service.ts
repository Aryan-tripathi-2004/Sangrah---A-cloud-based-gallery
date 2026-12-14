import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  NotificationCategory,
  NotificationCountsResponse,
  NotificationListResponse,
  NotificationPreferences,
} from '../models/api.models';
import { API_BASE_URL } from '../../config/api.tokens';

@Injectable({ providedIn: 'root' })
export class NotificationApiService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${inject(API_BASE_URL)}/api/v1`;

  getUnreadNotificationCount(): Observable<{ unreadCount: number }> {
    return this.http.get<{ unreadCount: number }>(`${this.baseUrl}/notifications/unread-count`);
  }

  getNotificationCounts(): Observable<NotificationCountsResponse> {
    return this.http.get<NotificationCountsResponse>(`${this.baseUrl}/notifications/counts`);
  }

  getNotifications(
    skip: number = 0,
    limit: number = 50,
    category?: NotificationCategory | null
  ): Observable<NotificationListResponse> {
    let params = new HttpParams()
      .set('skip', skip.toString())
      .set('limit', limit.toString());
    if (category) {
      params = params.set('category', category);
    }
    return this.http.get<NotificationListResponse>(`${this.baseUrl}/notifications`, { params });
  }

  getPreferences(): Observable<NotificationPreferences> {
    return this.http.get<NotificationPreferences>(`${this.baseUrl}/notifications/preferences`);
  }

  updatePreferences(payload: Partial<NotificationPreferences>): Observable<NotificationPreferences> {
    return this.http.put<NotificationPreferences>(`${this.baseUrl}/notifications/preferences`, payload);
  }

  deleteNotification(notificationId: string): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/notifications/${notificationId}`);
  }

  markNotificationRead(notificationId: string): Observable<{ success?: boolean; [key: string]: unknown }> {
    return this.http.patch<{ success?: boolean; [key: string]: unknown }>(`${this.baseUrl}/notifications/status`, {
      notificationIds: [notificationId],
      read: true
    });
  }

  markAllNotificationsRead(): Observable<{ success?: boolean; [key: string]: unknown }> {
    return this.http.patch<{ success?: boolean; [key: string]: unknown }>(`${this.baseUrl}/notifications/status`, {
      notificationIds: [],
      read: true
    });
  }
}
