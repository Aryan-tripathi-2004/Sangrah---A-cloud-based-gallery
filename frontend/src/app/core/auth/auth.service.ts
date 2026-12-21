import { Injectable, inject, PLATFORM_ID, signal, DestroyRef } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { isPlatformBrowser, DOCUMENT } from '@angular/common';
import { Router } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { map, catchError, tap, shareReplay, finalize } from 'rxjs/operators';
import { AuthApiService } from '../api/services/auth-api.service';
import { UserApiService } from '../api/services/user-api.service';
import { AuthResponse, User } from '../api/models/api.models';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly authApi = inject(AuthApiService);
  private readonly userApi = inject(UserApiService);
  private readonly router = inject(Router);
  private readonly platformId = inject(PLATFORM_ID);
  private readonly document = inject(DOCUMENT);
  private readonly destroyRef = inject(DestroyRef);
  private profileLoadInFlight$: Observable<User> | null = null;

  private readonly isAuthenticatedSignal = signal<boolean>(this.hasToken());
  public readonly isAuthenticated = this.isAuthenticatedSignal.asReadonly();
  public readonly isAuthenticated$ = toObservable(this.isAuthenticatedSignal);

  private readonly tokenSignal = signal<string | null>(this.getStoredToken());
  public readonly token = this.tokenSignal.asReadonly();
  public readonly token$ = toObservable(this.tokenSignal);

  public readonly currentUser = this.authApi.currentUser;
  public readonly currentUser$ = this.authApi.currentUser$;

  private refreshInProgress$: Observable<string> | null = null;
  private refreshTimer: ReturnType<typeof setTimeout> | null = null;
  private listenersInitialized = false;

  private isBrowser(): boolean {
    return isPlatformBrowser(this.platformId);
  }

  public isTokenExpired(token: string | null): boolean {
    if (!token) return true;
    const expiry = this.getTokenExpiryMillis(token);
    if (!expiry) return true;
    return expiry <= Date.now();
  }

  private hasToken(): boolean {
    if (!this.isBrowser()) {
      return false;
    }
    const token = localStorage.getItem('token');
    if (!token) {
      return false;
    }
    if (this.isTokenExpired(token)) {
      const refreshToken = localStorage.getItem('refreshToken');
      if (!refreshToken || this.isTokenExpired(refreshToken)) {
        return false;
      }
    }
    return true;
  }

  private getStoredToken(): string | null {
    if (!this.isBrowser()) {
      return null;
    }
    return localStorage.getItem('token');
  }

  private getStoredRefreshToken(): string | null {
    if (!this.isBrowser()) {
      return null;
    }
    return localStorage.getItem('refreshToken');
  }

  public readonly pendingOnboarding = signal<boolean>(false);

  login(email: string, password: string): Observable<AuthResponse> {
    return this.authApi.login({ email, password }).pipe(
      tap((response) => {
        if (response.recoveryRequired) {
          return;
        }
        this.handleAuthSuccess(response.token, response.refreshToken);
      })
    );
  }

  recoverAccount(recoveryToken: string): Observable<AuthResponse> {
    return this.authApi.recoverAccount(recoveryToken).pipe(
      tap((response) => {
        this.handleAuthSuccess(response.token, response.refreshToken);
      })
    );
  }

  register(email: string, password: string, displayName: string, username: string): Observable<AuthResponse> {
    return this.authApi.register({ email, password, displayName, username }).pipe(
      tap((response) => {
        this.pendingOnboarding.set(true);
        if (this.isBrowser()) {
          localStorage.setItem('sangrah_onboarding_pending', 'true');
        }
        this.handleAuthSuccess(response.token, response.refreshToken);
      })
    );
  }

  hasPendingOnboarding(): boolean {
    if (this.pendingOnboarding()) return true;
    if (this.isBrowser()) {
      return localStorage.getItem('sangrah_onboarding_pending') === 'true';
    }
    return false;
  }

  dismissOnboarding(): void {
    this.pendingOnboarding.set(false);
    if (this.isBrowser()) {
      localStorage.removeItem('sangrah_onboarding_pending');
    }
  }

  private handleAuthSuccess(token: string, refreshToken?: string): void {
    if (this.isBrowser()) {
      localStorage.setItem('token', token);
      if (refreshToken) {
        localStorage.setItem('refreshToken', refreshToken);
      }
    }
    this.tokenSignal.set(token);
    this.isAuthenticatedSignal.set(true);
    this.initVisibilityAndNetworkListeners();
    this.ensureCurrentUserLoaded();
    this.scheduleProactiveRefresh(token);
  }

  clearLocalSession(): void {
    this.cancelProactiveRefresh();
    if (this.isBrowser()) {
      localStorage.removeItem('token');
      localStorage.removeItem('refreshToken');
    }
    this.tokenSignal.set(null);
    this.isAuthenticatedSignal.set(false);
    this.authApi.setCurrentUser(null);
  }

  logout(): void {
    this.cancelProactiveRefresh();
    this.authApi.logout();
    this.clearLocalSession();
    this.router.navigate(['/login']);
  }

  /**
   * Ends the local session without issuing a remote logout request (used when an auth
   * check or refresh has already failed with 401/expired session).
   */
  expireSession(): void {
    const hadSession = Boolean(this.tokenSignal() || this.isAuthenticatedSignal() || this.getStoredToken());
    this.clearLocalSession();
    if (hadSession && !this.router.url.startsWith('/login')) {
      this.router.navigate(['/login']);
    }
  }

  public checkSession(): boolean {
    if (!this.hasToken()) {
      if (this.isAuthenticatedSignal()) {
        this.clearLocalSession();
      }
      return false;
    }
    return true;
  }

  getToken(): string | null {
    return this.tokenSignal() ?? this.getStoredToken();
  }

  /**
   * Restore auth state on application startup or page reload.
   */
  restoreAuthState(): void {
    if (!this.isBrowser()) return;

    const token = this.getStoredToken();
    const refreshToken = this.getStoredRefreshToken();

    if (!token) {
      this.clearLocalSession();
      return;
    }

    if (this.isTokenExpired(token)) {
      if (!refreshToken || this.isTokenExpired(refreshToken)) {
        console.warn('⚠️ [AuthService] Stored token expired. Clearing unauthenticated session.');
        this.clearLocalSession();
        return;
      }

      console.log('🔄 [AuthService] Stored access token expired on startup. Refreshing...');
      this.refreshToken().subscribe({
        next: () => console.log('✅ [AuthService] Session restored via refresh token'),
        error: (err: unknown) => {
          console.warn('⚠️ [AuthService] Startup refresh failed. Session invalidated:', err);
          this.clearLocalSession();
        }
      });
      return;
    }

    this.tokenSignal.set(token);
    this.isAuthenticatedSignal.set(true);
    this.initVisibilityAndNetworkListeners();
    this.ensureCurrentUserLoaded();

    const expiry = this.getTokenExpiryMillis(token);
    const now = Date.now();
    if (expiry && (expiry - now < 120000)) {
      this.refreshToken().subscribe({
        error: (err: unknown) => console.warn('⚠️ [AuthService] Near-expiry refresh notice:', err)
      });
    } else {
      this.scheduleProactiveRefresh(token);
    }
    console.log('🔄 [AuthService] Valid auth state restored from localStorage');
  }

  /**
   * Ensure the reactive currentUser signal is populated so navbar and shared views display
   * the user's latest profile picture and display name across page reloads.
   */
  public ensureCurrentUserLoaded(force = false): void {
    if (!this.isBrowser() || !this.isAuthenticatedSignal()) {
      return;
    }
    if (!force && this.authApi.getCurrentUser()) {
      return;
    }
    if (this.profileLoadInFlight$) {
      return;
    }
    const request$ = this.userApi.getProfile().pipe(
      shareReplay(1),
      finalize(() => {
        if (this.profileLoadInFlight$ === request$) {
          this.profileLoadInFlight$ = null;
        }
      })
    );
    this.profileLoadInFlight$ = request$;
    request$.pipe(
      catchError((err: unknown) => {
        console.warn('⚠️ [AuthService] Could not hydrate current user profile:', err);
        return of(null);
      })
    ).subscribe();
  }

  /**
   * Centralized, deduplicated refresh pipeline.
   * Concurrent 401s share the same in-flight HTTP request.
   */
  refreshToken(): Observable<string> {
    if (this.refreshInProgress$) {
      return this.refreshInProgress$;
    }

    const refreshToken = this.getStoredRefreshToken();
    if (!refreshToken) {
      return throwError(() => new Error('No refresh token available'));
    }

    this.refreshInProgress$ = this.authApi.refreshAccessToken().pipe(
      map((response) => {
        const newToken = response.token;
        if (newToken) {
          this.handleAuthSuccess(newToken, response.refreshToken);
        }
        return newToken;
      }),
      shareReplay(1),
      finalize(() => {
        this.refreshInProgress$ = null;
      })
    );

    return this.refreshInProgress$;
  }

  /**
   * Schedules a proactive refresh before the access token expires.
   */
  private scheduleProactiveRefresh(token: string): void {
    this.cancelProactiveRefresh();
    if (!this.isBrowser()) return;

    const expiry = this.getTokenExpiryMillis(token);
    if (!expiry) return;

    const now = Date.now();
    // Proactively refresh 90 seconds before expiration, minimum 5 second buffer
    const delayMs = Math.max(5000, expiry - now - 90000);

    console.log(`⏱️ [AuthService] Scheduled proactive token refresh in ${Math.round(delayMs / 1000)}s`);
    this.refreshTimer = setTimeout(() => {
      console.log('🔄 [AuthService] Proactive refresh timer fired');
      this.refreshToken().subscribe({
        next: () => console.log('✅ [AuthService] Proactive token refresh succeeded'),
        error: (err: unknown) => console.warn('⚠️ [AuthService] Proactive token refresh failed:', err)
      });
    }, delayMs);
  }

  private cancelProactiveRefresh(): void {
    if (this.refreshTimer) {
      clearTimeout(this.refreshTimer);
      this.refreshTimer = null;
    }
  }

  /**
   * Refreshes token if needed when user returns to tab or network reconnects.
   */
  private initVisibilityAndNetworkListeners(): void {
    if (!this.isBrowser() || this.listenersInitialized) return;
    this.listenersInitialized = true;

    const windowRef = this.document.defaultView;
    if (!windowRef) return;

    const checkAndRefresh = () => {
      const token = this.getStoredToken();
      if (!token) return;
      const expiry = this.getTokenExpiryMillis(token);
      if (expiry && (expiry - Date.now() < 120000)) {
        console.log('🔄 [AuthService] Tab resumed / network reconnected with near-expired token. Refreshing...');
        this.refreshToken().subscribe({
          error: (err: unknown) => console.warn('⚠️ [AuthService] Resume refresh notice:', err)
        });
      }
    };

    windowRef.addEventListener('focus', checkAndRefresh);
    windowRef.addEventListener('online', checkAndRefresh);
    this.destroyRef.onDestroy(() => {
      windowRef.removeEventListener('focus', checkAndRefresh);
      windowRef.removeEventListener('online', checkAndRefresh);
    });
  }

  private getTokenExpiryMillis(token: string): number | null {
    try {
      const parts = token.split('.');
      if (parts.length < 2) return null;
      const payload = parts[1];
      const base64 = payload.replace(/-/g, '+').replace(/_/g, '/');
      const padded = base64 + '='.repeat((4 - (base64.length % 4)) % 4);
      const decoded = JSON.parse(atob(padded));
      return typeof decoded.exp === 'number' ? decoded.exp * 1000 : null;
    } catch {
      return null;
    }
  }

  /**
   * Get current user ID by fetching profile from API
   */
  getCurrentUserId(): Observable<string> {
    return this.userApi.getProfile().pipe(
      map((profile) => profile.id || ''),
      catchError((error) => {
        console.error('Failed to get current user ID:', error);
        return throwError(() => error);
      })
    );
  }
}
