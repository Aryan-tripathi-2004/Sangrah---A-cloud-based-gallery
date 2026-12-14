import { inject } from '@angular/core';
import { CanActivateFn, Router, ActivatedRouteSnapshot, UrlTree } from '@angular/router';

/**
 * Validates that an event ID is present in route parameters; detailed visibility,
 * protected access-request prompts, and private 403 messaging are handled inside EventDetailComponent
 * so shared links work uniformly for every event visibility level.
 */
export const eventAccessGuard: CanActivateFn = (route: ActivatedRouteSnapshot): boolean | UrlTree => {
  const router = inject(Router);
  const eventId = route.paramMap.get('id') || '';
  if (!eventId.trim()) {
    return router.createUrlTree(['/events']);
  }
  return true;
};
