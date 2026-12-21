import { Routes } from '@angular/router';
import { authGuard, publicGuard } from './core/auth/auth.guard';
import { eventAccessGuard } from './features/events/event-access.guard';

export const routes: Routes = [
  // Public routes
  {
    path: '',
    loadComponent: () => import('./features/home/home.component').then((m) => m.HomeComponent),
    data: { title: 'Home' },
  },
  {
    path: 'about',
    loadComponent: () => import('./features/about/about.component').then((m) => m.AboutComponent),
    data: { title: 'About' },
  },
  {
    path: 'login',
    loadComponent: () => import('./features/auth/login.component').then((m) => m.LoginComponent),
    canActivate: [publicGuard],
    data: { title: 'Sign In' },
  },
  {
    path: 'signup',
    loadComponent: () => import('./features/auth/signup.component').then((m) => m.SignupComponent),
    canActivate: [publicGuard],
    data: { title: 'Sign Up' },
  },
  {
    path: 'u/:username',
    loadComponent: () =>
      import('./features/profile/public-profile.component').then((m) => m.PublicProfileComponent),
    data: { title: 'Profile' },
  },

  // Primary authenticated routes
  {
    path: 'events',
    loadComponent: () =>
      import('./features/events/events-list.component').then((m) => m.EventsListComponent),
    canActivate: [authGuard],
    data: { title: 'Events' },
  },
  {
    path: 'events/create',
    loadComponent: () =>
      import('./features/events/event-create.component').then((m) => m.EventCreateComponent),
    canActivate: [authGuard],
    data: { title: 'Create Event' },
  },
  {
    path: 'events/:id',
    loadComponent: () =>
      import('./features/events/event-detail.component').then((m) => m.EventDetailComponent),
    canActivate: [authGuard, eventAccessGuard],
    data: { title: 'Event Details' },
  },
  {
    path: 'gallery',
    loadComponent: () =>
      import('./features/gallery/gallery-page.component').then((m) => m.GalleryPageComponent),
    canActivate: [authGuard],
    data: { title: 'Gallery' },
  },
  {
    path: 'billing',
    loadComponent: () =>
      import('./features/billing/billing-page.component').then((m) => m.BillingPageComponent),
    canActivate: [authGuard],
    data: { title: 'Billing' },
  },
  {
    path: 'requests',
    loadComponent: () =>
      import('./features/requests/requests-hub.component').then((m) => m.RequestsHubComponent),
    canActivate: [authGuard],
    data: { title: 'Requests' },
  },
  {
    path: 'notifications',
    loadComponent: () =>
      import('./features/notifications/notifications-page.component').then(
        (m) => m.NotificationsPageComponent
      ),
    canActivate: [authGuard],
    data: { title: 'Notifications' },
  },
  {
    path: 'profile',
    loadComponent: () =>
      import('./features/profile/profile.component').then((m) => m.ProfileComponent),
    canActivate: [authGuard],
    data: { title: 'Profile' },
  },
  {
    path: 'settings',
    loadComponent: () =>
      import('./features/settings/settings.component').then((m) => m.SettingsComponent),
    canActivate: [authGuard],
    data: { title: 'Account Settings' },
  },

  // Backward compatibility redirects
  { path: 'register', redirectTo: 'signup', pathMatch: 'full' },
  { path: 'event', redirectTo: 'events', pathMatch: 'full' },
  { path: 'event/create', redirectTo: 'events/create', pathMatch: 'full' },
  { path: 'event/:id', redirectTo: 'events/:id' },
  { path: 'pending-requests', redirectTo: 'requests', pathMatch: 'full' },
  { path: 'pending-requests/:eventId', redirectTo: 'requests' },

  // Removed dashboard -> 404 per approved design
  {
    path: 'dashboard',
    loadComponent: () =>
      import('./shared/ui/not-found.component').then((m) => m.NotFoundComponent),
    data: { title: 'Page Not Found' },
  },

  // Wildcard 404
  {
    path: '**',
    loadComponent: () =>
      import('./shared/ui/not-found.component').then((m) => m.NotFoundComponent),
    data: { title: 'Page Not Found' },
  },
];
