import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { tap } from 'rxjs/operators';
import { User } from '../models/api.models';
import { AuthApiService } from './auth-api.service';
import { API_BASE_URL } from '../../config/api.tokens';

@Injectable({ providedIn: 'root' })
export class UserApiService {
  private readonly http = inject(HttpClient);
  private readonly authApi = inject(AuthApiService);
  private readonly baseUrl = `${inject(API_BASE_URL)}/api/v1`;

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

  uploadProfilePicture(file: File): Observable<User> {
    const formData = new FormData();
    formData.append('file', file);
    return this.http.post<User>(`${this.baseUrl}/users/profile/picture`, formData).pipe(
      tap((user) => this.authApi.setCurrentUser(user))
    );
  }

  deleteAccount(): Observable<void> {
    return this.http.delete<void>(`${this.baseUrl}/users/profile`).pipe(
      tap(() => this.authApi.setCurrentUser(null))
    );
  }
}
