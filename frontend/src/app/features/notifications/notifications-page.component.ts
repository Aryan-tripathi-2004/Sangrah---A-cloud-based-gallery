import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import {
  Notification,
  NotificationCategory,
  NotificationCountsResponse,
} from '../../core/api/models/api.models';
import { NotificationApiService } from '../../core/api/services/notification-api.service';
import { EventApiService } from '../../core/api/services/event-api.service';
import { extractErrorMessage } from '../../core/errors/api-error.model';
import { LayoutComponent } from '../../shared/layout/layout.component';
import { UiToastService } from '../../shared/ui/toast.service';
import { UiEmptyStateComponent } from '../../shared/ui/ui-empty-state.component';

interface CategorySidebarOption {
  id: 'ALL' | NotificationCategory;
  label: string;
}

interface NotificationGroup {
  label: string;
  items: Notification[];
}

@Component({
  selector: 'app-notifications-page',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, RouterLink, LayoutComponent, UiEmptyStateComponent],
  templateUrl: './notifications-page.component.html',
})
export class NotificationsPageComponent implements OnInit {
  private readonly api = inject(NotificationApiService);
  private readonly eventApi = inject(EventApiService);
  private readonly toast = inject(UiToastService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);

  readonly categories: CategorySidebarOption[] = [
    { id: 'ALL', label: 'All Notifications' },
    { id: 'EVENT_UPDATES', label: 'Event Updates' },
    { id: 'ACCESS_REQUESTS', label: 'Access Requests' },
    { id: 'MEDIA_UPLOADS', label: 'Media Uploads' },
    { id: 'BILLING_PAYMENTS', label: 'Billing & Payments' },
    { id: 'ACCOUNT_SECURITY', label: 'Account & Security' },
  ];

  readonly mobileSidebarOpen = signal<boolean>(false);
  readonly selectedCategory = signal<'ALL' | NotificationCategory>('ALL');
  readonly notifications = signal<Notification[]>([]);
  readonly counts = signal<NotificationCountsResponse>({
    totalCount: 0,
    unreadCount: 0,
    categoryTotalCounts: {},
    categoryUnreadCounts: {},
  });
  readonly loading = signal<boolean>(true);
  readonly loadError = signal<string | null>(null);
  readonly markingAll = signal<boolean>(false);

  readonly activeCategoryLabel = computed(() => {
    const selected = this.selectedCategory();
    return this.categories.find((c) => c.id === selected)?.label || 'All Notifications';
  });

  readonly groupedNotifications = computed<NotificationGroup[]>(() => {
    const items = this.notifications();
    const groupsMap = new Map<string, Notification[]>();
    const now = new Date();
    const todayStr = this.dayKey(now);
    const yesterday = new Date(now);
    yesterday.setDate(now.getDate() - 1);
    const yesterdayStr = this.dayKey(yesterday);

    for (const n of items) {
      const d = n.createdAt ? new Date(n.createdAt) : new Date();
      const key = this.dayKey(d);
      let label = d.toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' });
      if (key === todayStr) label = 'Today';
      else if (key === yesterdayStr) label = 'Yesterday';

      if (!groupsMap.has(label)) groupsMap.set(label, []);
      groupsMap.get(label)!.push(n);
    }

    return Array.from(groupsMap.entries()).map(([label, list]) => ({ label, items: list }));
  });

  ngOnInit(): void {
    const qpCat = this.route.snapshot.queryParamMap.get('category') as NotificationCategory | null;
    if (qpCat && this.categories.some((c) => c.id === qpCat)) {
      this.selectedCategory.set(qpCat);
    }
    this.loadData();
  }

  selectCategory(cat: 'ALL' | NotificationCategory): void {
    this.selectedCategory.set(cat);
    this.mobileSidebarOpen.set(false);
    this.loadListOnly();
  }

  loadData(): void {
    this.loading.set(true);
    this.loadError.set(null);
    const cat = this.selectedCategory() === 'ALL' ? null : (this.selectedCategory() as NotificationCategory);
    let listError: string | null = null;

    forkJoin({
      counts: this.api.getNotificationCounts().pipe(
        catchError(() =>
          of({ totalCount: 0, unreadCount: 0, categoryTotalCounts: {}, categoryUnreadCounts: {} })
        )
      ),
      list: this.api.getNotifications(0, 60, cat).pipe(
        catchError((err) => {
          listError = extractErrorMessage(err, 'Failed to load notifications.');
          return of({ notifications: [], unreadCount: 0 });
        })
      ),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ counts, list }) => {
          this.counts.set(counts);
          this.notifications.set(list.notifications || []);
          if (listError) {
            this.loadError.set(listError);
            this.toast.error(listError);
          }
          this.loading.set(false);
        },
        error: () => {
          this.loading.set(false);
          this.loadError.set('Failed to load notifications.');
          this.toast.error('Failed to load notifications.');
        },
      });
  }

  private loadListOnly(): void {
    this.loading.set(true);
    this.loadError.set(null);
    const cat = this.selectedCategory() === 'ALL' ? null : (this.selectedCategory() as NotificationCategory);
    this.api
      .getNotifications(0, 60, cat)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (res) => {
          this.notifications.set(res.notifications || []);
          this.loading.set(false);
        },
        error: (err) => {
          const msg = extractErrorMessage(err, 'Unable to load notifications.');
          this.loadError.set(msg);
          this.loading.set(false);
          this.toast.error(msg);
        },
      });
  }

  getCategoryTotal(catId: 'ALL' | NotificationCategory): number {
    const c = this.counts();
    if (catId === 'ALL') return c.totalCount ?? 0;
    return c.categoryTotalCounts?.[catId] ?? 0;
  }

  getCategoryUnread(catId: 'ALL' | NotificationCategory): number {
    const c = this.counts();
    if (catId === 'ALL') return c.unreadCount ?? 0;
    return c.categoryUnreadCounts?.[catId] ?? 0;
  }

  markAllRead(): void {
    this.markingAll.set(true);
    this.api
      .markAllNotificationsRead()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.markingAll.set(false);
          this.notifications.update((list) => list.map((n) => ({ ...n, read: true })));
          this.toast.success('All notifications marked as read.');
          this.loadData();
        },
        error: (err) => {
          this.markingAll.set(false);
          this.toast.error(extractErrorMessage(err, 'Failed to mark notifications as read.'));
        },
      });
  }

  deleteNotification(ev: globalThis.Event, notificationId: string): void {
    ev.stopPropagation();
    this.api
      .deleteNotification(notificationId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.notifications.update((list) => list.filter((n) => n.id !== notificationId));
          this.loadCounts();
        },
        error: (err) => this.toast.error(extractErrorMessage(err, 'Failed to remove notification.')),
      });
  }

  openNotification(n: Notification): void {
    if (!n.read) {
      this.api
        .markNotificationRead(n.id)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: () => {
            this.notifications.update((list) =>
              list.map((item) => (item.id === n.id ? { ...item, read: true } : item))
            );
            this.loadCounts();
          },
        });
    }

    const p = n.payload || {};
    const t = (n.type || '').toUpperCase();
    if (p['eventId']) {
      if (t.includes('REQUEST') || t.includes('SUBMITTED')) {
        this.router.navigate(['/requests'], { queryParams: { eventId: p['eventId'] } });
        return;
      }
      this.router.navigate(['/events', p['eventId']]);
      return;
    }
    if (n.category === 'BILLING_PAYMENTS' || t.includes('INVOICE') || t.includes('PAYMENT')) {
      this.router.navigate(['/billing'], { queryParams: { section: 'invoices' } });
      return;
    }
    if (n.category === 'ACCOUNT_SECURITY' || t.includes('PASSWORD') || t.includes('ACCOUNT')) {
      this.router.navigate(['/settings']);
    }
  }

  getPreviewIds(n: Notification): string[] {
    const raw = n.payload?.['previewMediaIds'];
    if (!Array.isArray(raw)) return [];
    return raw.slice(0, 3);
  }

  getExtraPreviewCount(n: Notification): number {
    const raw = n.payload?.['previewMediaIds'];
    if (!Array.isArray(raw)) return 0;
    return Math.max(0, raw.length - 3);
  }

  getMediaThumbUrl(mediaId: string): string {
    return this.eventApi.getMediaFileUrl(mediaId);
  }

  getNotificationTitle(n: Notification): string {
    const p = n.payload || {};
    if (typeof p['title'] === 'string' && p['title'].trim()) return p['title'];
    if (typeof p['actorName'] === 'string' && p['eventTitle']) {
      return `${p['actorName']} updated ${p['eventTitle']}`;
    }
    return (n.type || 'Notification').replaceAll('_', ' ').toLowerCase();
  }

  getNotificationSubtitle(n: Notification): string {
    const p = n.payload || {};
    if (p['invoiceId']) {
      const parts = [p['amountDisplay'] ? `Amount: ${p['amountDisplay']}` : '', p['dueInfo'] || ''].filter(Boolean);
      return parts.join(' • ') || String(p['message'] || '');
    }
    if (p['eventTitle'] && p['requesterEmail']) {
      return `From ${p['requesterEmail']} • ${p['eventTitle']}`;
    }
    if (p['eventTitle']) return `in ${p['eventTitle']}`;
    return String(p['message'] || '');
  }

  private loadCounts(): void {
    this.api
      .getNotificationCounts()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (c) => this.counts.set(c),
      });
  }

  private dayKey(d: Date): string {
    return `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;
  }
}
