import { InjectionToken } from '@angular/core';
import { environment } from '../../../environments/environment';

/**
 * Injectable API origin base URL (defaults to environment.apiUrl without hardcoded localhost literals).
 */
export const API_BASE_URL = new InjectionToken<string>('API_BASE_URL', {
  providedIn: 'root',
  factory: () => environment.apiUrl,
});
