import { HttpErrorResponse } from '@angular/common/http';
import { NormalizedApiError } from './api-error.model';

export interface PurgeWindowInfo {
  active: boolean;
  message: string;
  resumesAt?: string;
}

export function isNightlyPurgeWindowError(error: unknown): PurgeWindowInfo | null {
  if (error instanceof NormalizedApiError) {
    if (error.errorCode === 'NIGHTLY_PURGE_WINDOW_ACTIVE' || (error.status === 409 && /11:55|nightly purge/i.test(error.detail))) {
      return {
        active: true,
        message: error.detail || 'Soft deletes and restores are paused between 11:55 PM and 12:00 AM IST.',
        resumesAt: error.resumesAt,
      };
    }
  }
  if (error instanceof HttpErrorResponse && error.status === 409 && error.error && typeof error.error === 'object') {
    const body = error.error as { errorCode?: string; detail?: string; message?: string; resumesAt?: string };
    if (body.errorCode === 'NIGHTLY_PURGE_WINDOW_ACTIVE') {
      return {
        active: true,
        message: body.detail || body.message || 'Soft deletes and restores are paused between 11:55 PM and 12:00 AM IST.',
        resumesAt: body.resumesAt,
      };
    }
  }
  return null;
}

export function isCurrentlyInIstPurgeWindow(now: Date = new Date()): boolean {
  try {
    const parts = new Intl.DateTimeFormat('en-GB', {
      timeZone: 'Asia/Kolkata',
      hour12: false,
      hour: '2-digit',
      minute: '2-digit',
    }).formatToParts(now);
    const hour = Number(parts.find((p) => p.type === 'hour')?.value ?? '0');
    const minute = Number(parts.find((p) => p.type === 'minute')?.value ?? '0');
    return hour === 23 && minute >= 55;
  } catch {
    return false;
  }
}

function toIstDateKey(date: Date): string {
  return new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Kolkata',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(date);
}

/**
 * Deleted media can be restored or manually permanently deleted ONLY on the same IST calendar day
 * before the 11:55 PM IST nightly purge cutoff and before it is permanently purged.
 */
export function isWithinSameDayIstTrashWindow(
  deletedAt?: string | null,
  permanentlyDeletedAt?: string | null,
  now: Date = new Date()
): boolean {
  if (!deletedAt || permanentlyDeletedAt) {
    return false;
  }
  const deletedDate = new Date(deletedAt);
  if (Number.isNaN(deletedDate.getTime()) || isCurrentlyInIstPurgeWindow(now)) {
    return false;
  }
  try {
    return toIstDateKey(deletedDate) === toIstDateKey(now);
  } catch {
    return false;
  }
}

export function formatIstTimeRemaining(resumesAt?: string, now: Date = new Date()): string {
  if (!resumesAt) {
    return '12:00 AM IST';
  }
  const target = new Date(resumesAt);
  if (Number.isNaN(target.getTime())) {
    return '12:00 AM IST';
  }
  const diffSec = Math.max(0, Math.ceil((target.getTime() - now.getTime()) / 1000));
  const mins = Math.floor(diffSec / 60);
  const secs = diffSec % 60;
  return `${mins}m ${secs.toString().padStart(2, '0')}s (12:00 AM IST)`;
}
