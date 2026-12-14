import {
  Component,
  OnInit,
  output,
  inject,
  input,
  ChangeDetectionStrategy,
  signal,
  DestroyRef,
  PLATFORM_ID,
  NgZone,
  Pipe,
  PipeTransform,
} from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NotificationApiService } from '../../core/api/services/notification-api.service';
import { Notification } from '../../core/api/models/api.models';
import { NotificationService } from '../../core/notifications/notification.service';

export const NOTIFICATION_TITLES: Record<string, string> = {
  COLLABORATOR_ADDED: 'Added as Collaborator',
  COLLABORATOR_REMOVED: 'Removed from Event',
  ACCESS_REQUEST: 'Access Request',
  ACCESS_REQUEST_RECEIVED: 'New Access Request',
  ACCESS_APPROVED: 'Access Approved',
  ACCESS_REQUEST_APPROVED: 'Access Approved',
  ACCESS_REJECTED: 'Access Rejected',
  ACCESS_REQUEST_REJECTED: 'Access Rejected',
  ACCESS_REVOKED: 'Access Revoked',
  MEDIA_UPLOADED: 'New Media Uploaded',
  MEDIA_APPROVED: 'Media Approved',
  MEDIA_REJECTED: 'Media Rejected',
  EVENT_CREATED: 'Event Created',
  EVENT_UPDATED: 'Event Updated',
  EVENT_DELETED: 'Event Moved to Deleted',
  EVENT_RESTORED: 'Event Restored',
  INVOICE_CREATED: 'Invoice Ready',
  INVOICE_PAID: 'Invoice Paid',
  PAYMENT_SUCCEEDED: 'Payment Succeeded',
  PAYMENT_FAILED: 'Payment Failed',
  STORAGE_THRESHOLD_REACHED: 'Storage Limit Alert',
  SECURITY_ALERT: 'Security Alert',
  PASSWORD_CHANGED: 'Password Updated',
  ACCOUNT_DELETION_SCHEDULED: 'Account Deletion Scheduled',
  ACCOUNT_RECOVERED: 'Account Restored',
};

@Pipe({
  name: 'notificationTitle',
  standalone: true,
  pure: true,
})
export class NotificationTitlePipe implements PipeTransform {
  transform(type: string): string {
    return NOTIFICATION_TITLES[type] || type;
  }
}

@Component({
  selector: 'app-notification-panel',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NotificationTitlePipe, RouterLink],
  templateUrl: './notification-panel.component.html',
})
export class NotificationPanelComponent implements OnInit {
  private readonly api = inject(NotificationApiService);
  private readonly router = inject(Router);
  private readonly platformId = inject(PLATFORM_ID);
  private readonly notificationService = inject(NotificationService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly ngZone = inject(NgZone);

  readonly closeRequested = output<void>();
  readonly triggerReload = input<boolean>(false);

  readonly notifications = signal<Notification[]>([]);
  readonly unreadCount = signal<number>(0);
  readonly isLoading = signal<boolean>(true);

  ngOnInit(): void {
    if (isPlatformBrowser(this.platformId)) {
      this.loadNotifications();
    }
  }

  public ensureLoaded(): void {
    if (!this.isLoading() && this.notifications().length === 0) {
      this.loadNotifications();
    }
  }

  loadNotifications(): void {
    this.isLoading.set(true);

    this.api.getNotifications(0, 12).pipe(
      takeUntilDestroyed(this.destroyRef)
    ).subscribe({
      next: (response) => {
        this.ngZone.run(() => {
          const items = Array.isArray(response?.notifications) ? response.notifications : [];
          const unread = response?.unreadCount || 0;
          this.notifications.set(items);
          this.unreadCount.set(unread);
          this.notificationService.setUnreadCount(unread);
          this.isLoading.set(false);
        });
      },
      error: (err) => {
        this.ngZone.run(() => {
          console.error('[Notification Panel] API Error:', err);
          this.isLoading.set(false);
          this.notifications.set([]);
        });
      },
    });
  }

  openNotification(notification: Notification): void {
    if (!notification.read) {
      this.markAsRead(notification);
    }
    const actionUrl = notification.payload?.['actionUrl'];
    if (typeof actionUrl === 'string' && actionUrl.startsWith('/')) {
      this.closePanel();
      this.router.navigateByUrl(actionUrl);
    }
  }

  markAsRead(notification: Notification): void {
    if (notification.read) return;

    this.api.markNotificationRead(notification.id).pipe(
      takeUntilDestroyed(this.destroyRef)
    ).subscribe({
      next: () => {
        this.notifications.update((items) =>
          items.map((n) => (n.id === notification.id ? { ...n, read: true } : n))
        );
        const newUnread = Math.max(0, this.unreadCount() - 1);
        this.unreadCount.set(newUnread);
        this.notificationService.decrementUnreadCount(1);
      },
      error: (err) => console.error('Failed to mark notification read:', err),
    });
  }

  markAllRead(): void {
    this.api.markAllNotificationsRead().pipe(
      takeUntilDestroyed(this.destroyRef)
    ).subscribe({
      next: () => {
        this.notifications.update((items) => items.map((n) => ({ ...n, read: true })));
        this.unreadCount.set(0);
        this.notificationService.setUnreadCount(0);
      },
      error: (err) => console.error('Failed to mark all notifications read:', err),
    });
  }

  refreshNotifications(): void {
    this.loadNotifications();
  }

  closePanel(): void {
    this.closeRequested.emit();
  }

  formatTime(createdAt: string): string {
    if (!createdAt) return 'Just now';
    const date = new Date(createdAt);
    const now = new Date();
    const diffMs = now.getTime() - date.getTime();
    const diffMins = Math.floor(diffMs / 60000);
    const diffHours = Math.floor(diffMs / 3600000);
    const diffDays = Math.floor(diffMs / 86400000);

    if (diffMins < 1) return 'Just now';
    if (diffMins < 60) return `${diffMins}m ago`;
    if (diffHours < 24) return `${diffHours}h ago`;
    if (diffDays < 7) return `${diffDays}d ago`;
    return date.toLocaleDateString();
  }
}
