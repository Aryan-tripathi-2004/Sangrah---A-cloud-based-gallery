export type ActivityVisualKind =
  | 'upload'
  | 'delete'
  | 'cover'
  | 'collaborator'
  | 'settings'
  | 'approval'
  | 'rejection'
  | 'profile'
  | 'default';

export interface TimestampedTimelineItem {
  readonly timestamp?: string | null;
}

export interface DateGroupedTimeline<T> {
  readonly key: string;
  readonly label: string;
  readonly entries: readonly T[];
}

interface VisualRule {
  readonly kind: ActivityVisualKind;
  readonly matches: (action: string, category: string, classificationTag: string) => boolean;
}

const TIMELINE_VISUAL_RULES: readonly VisualRule[] = [
  { kind: 'delete', matches: (act) => act.includes('DELETE') },
  { kind: 'cover', matches: (act, _cat, tag) => act.includes('COVER') || tag === 'EVENT_COVER' },
  { kind: 'rejection', matches: (act) => act.includes('REJECT') },
  { kind: 'approval', matches: (act) => act.includes('APPROV') || act.includes('ACCESS') },
  { kind: 'collaborator', matches: (act) => act.includes('COLLABORATOR') || act.includes('GUEST') },
  {
    kind: 'settings',
    matches: (act) =>
      act.includes('SETTING') ||
      act.includes('PERMISSION') ||
      act === 'EVENT_UPDATED' ||
      act === 'EVENT_CREATED',
  },
  { kind: 'profile', matches: (_act, cat) => cat === 'PROFILE_PICTURES' },
  { kind: 'upload', matches: (act) => act.includes('UPLOAD') },
];

function toLocalDateKey(date: Date): string {
  return `${date.getFullYear()}-${date.getMonth()}-${date.getDate()}`;
}

/**
 * Formats a calendar date as `Today, Dec 6, 2026`, `Yesterday, Dec 5, 2026`, or `Dec 4, 2026`.
 */
export function formatTimelineDateLabel(date: Date, referenceNow: Date = new Date()): string {
  const formatted = date.toLocaleDateString('en-US', {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
  });
  const key = toLocalDateKey(date);
  if (key === toLocalDateKey(referenceNow)) {
    return `Today, ${formatted}`;
  }
  const yesterday = new Date(referenceNow);
  yesterday.setDate(referenceNow.getDate() - 1);
  if (key === toLocalDateKey(yesterday)) {
    return `Yesterday, ${formatted}`;
  }
  return formatted;
}

/**
 * Groups ordered timeline records by local calendar day while preserving relative order.
 */
export function groupTimelineItemsByDate<T extends TimestampedTimelineItem>(
  items: readonly T[],
  referenceNow: Date = new Date()
): DateGroupedTimeline<T>[] {
  const groups = new Map<string, { label: string; entries: T[] }>();

  for (const item of items) {
    const parsed = item.timestamp ? new Date(item.timestamp) : referenceNow;
    const validDate = Number.isNaN(parsed.getTime()) ? referenceNow : parsed;
    const key = toLocalDateKey(validDate);

    let group = groups.get(key);
    if (!group) {
      group = {
        label: formatTimelineDateLabel(validDate, referenceNow),
        entries: [],
      };
      groups.set(key, group);
    }
    group.entries.push(item);
  }

  return Array.from(groups.entries()).map(([key, value]) => ({
    key,
    label: value.label,
    entries: value.entries,
  }));
}

/**
 * Maps an activity action/category/tag triple into a canonical timeline icon kind.
 */
export function resolveTimelineActionVisual(
  action?: string | null,
  category?: string | null,
  classificationTag?: string | null
): ActivityVisualKind {
  const act = (action || '').toUpperCase();
  const cat = (category || '').toUpperCase();
  const tag = (classificationTag || '').toUpperCase();

  for (const rule of TIMELINE_VISUAL_RULES) {
    if (rule.matches(act, cat, tag)) {
      return rule.kind;
    }
  }
  return 'default';
}

/**
 * Formats a signed storage byte delta (`+1.8 MB`, `-41.4 KB`, `0 B`).
 */
export function formatSignedStorageBytes(bytes: number | null | undefined): string {
  if (!bytes || bytes === 0) return '0 B';
  const abs = Math.abs(bytes);
  const k = 1024;
  const sizes = ['B', 'KB', 'MB', 'GB', 'TB'] as const;
  const i = Math.min(sizes.length - 1, Math.floor(Math.log(abs) / Math.log(k)));
  const formatted = `${parseFloat((abs / Math.pow(k, i)).toFixed(1))} ${sizes[i]}`;
  return `${bytes > 0 ? '+' : '-'}${formatted}`;
}
