import { Component, ChangeDetectionStrategy, computed, input, output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivityLogResponse } from '../../../../../core/api/services/billing-api.service';
import { formatBytes } from '../../../utils/billing-format.utils';

export type ActivityFilterPill =
  | 'ALL'
  | 'UPLOADS'
  | 'DELETIONS'
  | 'GALLERY'
  | 'EVENTS'
  | 'EVENT_COVERS'
  | 'PROFILE_PICTURES';

interface PillOption {
  readonly id: ActivityFilterPill;
  readonly label: string;
}

interface SummaryCardItem {
  readonly key: string;
  readonly icon: string;
  readonly iconClasses: string;
  readonly label: string;
  readonly value: string;
  readonly sublabel?: string;
  readonly colSpanTwo: boolean;
}

const PILL_OPTIONS: readonly PillOption[] = [
  { id: 'ALL', label: 'All Activities' },
  { id: 'UPLOADS', label: 'Uploads' },
  { id: 'DELETIONS', label: 'Deletions' },
  { id: 'GALLERY', label: 'Gallery' },
  { id: 'EVENTS', label: 'Events' },
  { id: 'EVENT_COVERS', label: 'Event Covers' },
  { id: 'PROFILE_PICTURES', label: 'Profile Pictures' },
];

@Component({
  selector: 'app-activity-summary-strip',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './activity-summary-strip.component.html',
})
export class ActivitySummaryStripComponent {
  readonly selectedPill = input.required<ActivityFilterPill>();
  readonly summary = input<ActivityLogResponse['summary'] | null>(null);
  readonly pillChange = output<ActivityFilterPill>();

  readonly pills = PILL_OPTIONS;

  readonly summaryCards = computed<readonly SummaryCardItem[]>(() => {
    const s = this.summary();
    if (!s) {
      return [];
    }
    const pill = this.selectedPill();
    switch (pill) {
      case 'UPLOADS':
        return [
          {
            key: 'total-uploads',
            icon: '↑',
            iconClasses: 'bg-emerald-50 text-emerald-600',
            label: 'Total Uploads',
            value: `${(s.totalUploadsCount ?? 0).toLocaleString()} Files`,
            colSpanTwo: true,
          },
          {
            key: 'total-upload-size',
            icon: '💾',
            iconClasses: 'bg-zinc-100 text-zinc-700',
            label: 'Total Upload Size',
            value: formatBytes(s.totalUploadsBytes),
            colSpanTwo: true,
          },
        ];
      case 'DELETIONS':
        return [
          {
            key: 'total-deletions',
            icon: '🗑',
            iconClasses: 'bg-rose-50 text-rose-600',
            label: 'Total Deletions',
            value: `${(s.totalDeletionsCount ?? 0).toLocaleString()} Files`,
            colSpanTwo: true,
          },
          {
            key: 'freed-space',
            icon: '♻️',
            iconClasses: 'bg-zinc-100 text-zinc-700',
            label: 'Freed Storage Space',
            value: formatBytes(s.totalDeletionsFreedBytes),
            colSpanTwo: true,
          },
        ];
      case 'GALLERY':
        return [
          {
            key: 'gallery-files',
            icon: '🖼',
            iconClasses: 'bg-zinc-100 text-zinc-700',
            label: 'Gallery Files',
            value: `${(s.galleryFilesCount ?? 0).toLocaleString()} Files`,
            colSpanTwo: true,
          },
          {
            key: 'gallery-storage',
            icon: '📦',
            iconClasses: 'bg-zinc-100 text-zinc-700',
            label: 'Total Gallery Storage',
            value: formatBytes(s.galleryFilesBytes),
            colSpanTwo: true,
          },
        ];
      case 'EVENTS':
        return [
          {
            key: 'events-activity',
            icon: '📅',
            iconClasses: 'bg-blue-50 text-blue-700',
            label: 'Events Activity',
            value: `${(s.eventsActivitiesCount ?? 0).toLocaleString()} Actions`,
            colSpanTwo: true,
          },
          {
            key: 'events-storage',
            icon: '📦',
            iconClasses: 'bg-zinc-100 text-zinc-700',
            label: 'Total Events Storage',
            value: formatBytes(s.eventsTotalBytes),
            colSpanTwo: true,
          },
        ];
      case 'EVENT_COVERS':
        return [
          {
            key: 'cover-actions',
            icon: '🖼️',
            iconClasses: 'bg-purple-50 text-purple-700',
            label: 'Event Cover Actions',
            value: `${(s.coverActivitiesCount ?? 0).toLocaleString()} Actions`,
            colSpanTwo: true,
          },
          {
            key: 'cover-volume',
            icon: '📦',
            iconClasses: 'bg-zinc-100 text-zinc-700',
            label: 'Event Covers Volume',
            value: formatBytes(s.coverActivitiesBytes ?? 0),
            colSpanTwo: true,
          },
        ];
      case 'PROFILE_PICTURES':
        return [
          {
            key: 'profile-pictures',
            icon: '👤',
            iconClasses: 'bg-amber-50 text-amber-700',
            label: 'Profile Pictures',
            value: `${(s.profilePicturesCount ?? 0).toLocaleString()} Files`,
            colSpanTwo: true,
          },
          {
            key: 'avatar-storage',
            icon: '📦',
            iconClasses: 'bg-zinc-100 text-zinc-700',
            label: 'Total Avatar Storage',
            value: formatBytes(s.profilePicturesBytes),
            colSpanTwo: true,
          },
        ];
      default:
        return [
          {
            key: 'all-uploads',
            icon: '↑',
            iconClasses: 'bg-emerald-50 text-emerald-600',
            label: 'Uploads',
            value: formatBytes(s.totalUploadsBytes),
            sublabel: `(${s.totalUploadsCount} files)`,
            colSpanTwo: false,
          },
          {
            key: 'all-deletions',
            icon: '🗑',
            iconClasses: 'bg-rose-50 text-rose-600',
            label: 'Deletions',
            value: formatBytes(s.totalDeletionsFreedBytes),
            sublabel: `(${s.totalDeletionsCount} files)`,
            colSpanTwo: false,
          },
          {
            key: 'all-gallery',
            icon: '🖼',
            iconClasses: 'bg-zinc-100 text-zinc-700',
            label: 'Gallery',
            value: formatBytes(s.galleryFilesBytes),
            sublabel: `(${s.galleryFilesCount} files)`,
            colSpanTwo: false,
          },
          {
            key: 'all-events',
            icon: '📅',
            iconClasses: 'bg-blue-50 text-blue-700',
            label: 'Events',
            value: formatBytes(s.eventsTotalBytes),
            sublabel: `(${s.eventsActivitiesCount} events)`,
            colSpanTwo: false,
          },
        ];
    }
  });
}
