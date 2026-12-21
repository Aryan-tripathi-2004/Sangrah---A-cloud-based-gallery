import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { tap } from 'rxjs/operators';
import {
  ChangePasswordPayload,
  PublicProfileResponse,
  User,
  UsernameAvailabilityResponse,
} from '../models/api.models';
import { AuthApiService } from './auth-api.service';
import { API_BASE_URL } from '../../config/api.tokens';

@Injectable({ providedIn: 'root' })
export class UserApiService {
  private readonly http = inject(HttpClient);
  private readonly authApi = inject(AuthApiService);
  private readonly baseUrl = `${inject(API_BASE_URL)}/api/v1`;

  checkUsernameAvailability(username: string): Observable<UsernameAvailabilityResponse> {
    const params = new HttpParams().set('username', username);
    return this.http.get<UsernameAvailabilityResponse>(`${this.baseUrl}/users/availability`, { params });
  }

  getPublicProfile(username: string): Observable<PublicProfileResponse> {
    return this.http.get<PublicProfileResponse>(`${this.baseUrl}/users/public/${encodeURIComponent(username)}`);
  }

  getProfile(): Observable<User> {
    return this.http.get<User>(`${this.baseUrl}/users/profile`).pipe(
      tap((user) => this.authApi.setCurrentUser(user))
    );
  }

  updateProfile(payload: Partial<User>): Observable<User> {
    return this.http.put<User>(`${this.baseUrl}/users/profile`, payload).pipe(
      tap((user) => this.authApi.setCurrentUser(user))
    );
  }

  changePassword(payload: ChangePasswordPayload): Observable<{ message?: string }> {
    return this.http.post<{ message?: string }>(`${this.baseUrl}/users/change-password`, payload);
  }

  uploadProfilePicture(file: File): Observable<User> {
    const formData = new FormData();
    formData.append('file', file);
    return this.http.post<User>(`${this.baseUrl}/users/profile/picture`, formData).pipe(
      tap((user) => this.authApi.setCurrentUser(user))
    );
  }

  deleteAccount(immediate = false): Observable<{ message?: string; scheduledPurgeAt?: string }> {
    const params = new HttpParams().set('immediate', String(immediate));
    return this.http.delete<{ message?: string; scheduledPurgeAt?: string }>(`${this.baseUrl}/users/profile`, { params }).pipe(
      tap(() => this.authApi.setCurrentUser(null))
    );
  }
}
