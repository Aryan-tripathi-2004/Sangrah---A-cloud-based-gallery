import { ActivityLogResponse } from '../../../../core/api/services/billing-api.service';
import {
  ActivityVisualKind,
  DateGroupedTimeline,
  formatTimelineDateLabel,
  groupTimelineItemsByDate,
  resolveTimelineActionVisual,
} from '../../../../shared/components/activity-timeline/activity-timeline.utils';

export type { ActivityVisualKind };

export type ActivityEntry = ActivityLogResponse['logs'][number];

export interface ActivityActionOption {
  readonly value: string;
  readonly label: string;
}

export type DateGroupedActivity = DateGroupedTimeline<ActivityEntry>;

export const ACTIVITY_ACTION_OPTIONS: readonly ActivityActionOption[] = [
  { value: '', label: 'All Actions' },
  { value: 'UPLOAD', label: 'Uploads' },
  { value: 'DELETE', label: 'Deletions' },
  { value: 'COVER', label: 'Covers' },
  { value: 'GALLERY', label: 'Gallery' },
  { value: 'EVENTS', label: 'Events' },
  { value: 'PROFILE', label: 'Profiles' },
  { value: 'COLLABORATORS', label: 'Collaborators & Access' },
  { value: 'SETTINGS', label: 'Event Settings' },
];

export function formatActivityGroupLabel(date: Date, referenceNow: Date = new Date()): string {
  return formatTimelineDateLabel(date, referenceNow);
}

export function groupActivityLogsByDate(
  logs: readonly ActivityEntry[],
  referenceNow: Date = new Date()
): DateGroupedActivity[] {
  return groupTimelineItemsByDate(logs, referenceNow);
}

export function resolveActivityVisual(log: ActivityEntry): ActivityVisualKind {
  return resolveTimelineActionVisual(log.action, log.category, log.classificationTag);
}

export function describeActivityPrimary(log: ActivityEntry): string {
  const act = (log.action || '').toUpperCase();
  const count = log.mediaAffectedCount ?? 1;
  const hasFile = Boolean(log.fileName && log.fileName !== '-');
  const fileLabel = hasFile ? log.fileName : 'media';

  if (act === 'COVER_UPLOADED' || (log.classificationTag === 'EVENT_COVER' && act.includes('UPLOAD'))) {
    return hasFile ? `uploaded event cover (${log.fileName})` : 'uploaded an event cover';
  }
  if (act === 'PERMANENT_DELETE') {
    return count > 1 ? `permanently deleted ${count} files` : `permanently deleted ${fileLabel}`;
  }
  if (act.includes('DELETE')) {
    return count > 1 ? `deleted ${count} files` : `deleted ${fileLabel}`;
  }
  if (act.includes('UPLOAD')) {
    if ((log.category || '').toUpperCase() === 'PROFILE_PICTURES') {
      return hasFile ? `updated profile picture (${log.fileName})` : 'updated profile picture';
    }
    return count > 1 ? `uploaded ${count} files` : `uploaded ${fileLabel}`;
  }
  if (act === 'MEDIA_APPROVED') {
    return hasFile ? `approved ${log.fileName}` : 'approved submitted media';
  }
  if (act === 'MEDIA_REJECTED') {
    return hasFile ? `rejected ${log.fileName}` : 'rejected submitted media';
  }
  if (act === 'EVENT_CREATED') {
    return 'created this event';
  }
  if (act === 'EVENT_UPDATED') {
    return 'updated event settings';
  }
  if (act === 'COLLABORATOR_ADDED') {
    return 'added a collaborator';
  }
  if (act === 'COLLABORATOR_REMOVED') {
    return 'removed a collaborator';
  }
  if (act === 'PERMISSIONS_UPDATED') {
    return 'updated collaborator permissions';
  }
  return (log.action || 'activity').replaceAll('_', ' ').toLowerCase();
}

export function describeActivitySecondary(log: ActivityEntry): string {
  const act = (log.action || '').toUpperCase();
  const target = (log.eventOrAlbum || '').trim();
  const details = (log.details || '').trim();

  if (target) {
    if (act.includes('DELETE')) {
      return `from ${target}`;
    }
    if (act.includes('UPLOAD') || act === 'COVER_UPLOADED') {
      return `to ${target}`;
    }
    if (details && !details.toLowerCase().includes(target.toLowerCase()) && !details.toLowerCase().includes('event details updated')) {
      return `${target} · ${details}`;
    }
    return `in ${target}`;
  }

  return details;
}
