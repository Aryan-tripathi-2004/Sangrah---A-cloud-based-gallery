import { Component, ChangeDetectionStrategy, computed, input } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivityLogResponse } from '../../../../../core/api/services/billing-api.service';
import { formatBytes, formatSignedBytes } from '../../../utils/billing-format.utils';

export type ActivityFilterPill = 'ALL';

type SummaryCardKind = 'uploads' | 'deletions' | 'storage' | 'actions';

interface SummaryCardItem {
  readonly key: string;
  readonly kind: SummaryCardKind;
  readonly label: string;
  readonly value: string;
  readonly sublabel: string;
  readonly badgeLabel: string;
  readonly toneClass: string;
}

@Component({
  selector: 'app-activity-summary-strip',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block' },
  imports: [CommonModule],
  templateUrl: './activity-summary-strip.component.html',
})
export class ActivitySummaryStripComponent {
  readonly summary = input<ActivityLogResponse['summary'] | null>(null);

  readonly summaryCards = computed<readonly SummaryCardItem[]>(() => {
    const s = this.summary();
    if (!s) return [];

    const netBytes = s.storageChangeBytes ?? ((s.totalUploadsBytes ?? 0) - (s.totalDeletionsFreedBytes ?? 0));
    const totalActions =
      s.totalActionsCount ??
      ((s.totalUploadsCount ?? 0) + (s.totalDeletionsCount ?? 0) + (s.coverActivitiesCount ?? 0));

    return [
      {
        key: 'total-uploads',
        kind: 'uploads',
        label: 'Total Uploads',
        value: (s.totalUploadsCount ?? 0).toLocaleString(),
        sublabel: `${formatBytes(s.totalUploadsBytes)} added`,
        badgeLabel: 'Added',
        toneClass: 'text-emerald-700 bg-emerald-50 border-emerald-200',
      },
      {
        key: 'total-deletions',
        kind: 'deletions',
        label: 'Total Deletions',
        value: (s.totalDeletionsCount ?? 0).toLocaleString(),
        sublabel: `${formatBytes(s.totalDeletionsFreedBytes)} freed`,
        badgeLabel: 'Freed',
        toneClass: 'text-red-700 bg-red-50 border-red-200',
      },
      {
        key: 'storage-change',
        kind: 'storage',
        label: 'Storage Change',
        value: formatSignedBytes(netBytes),
        sublabel: 'Net delta in period',
        badgeLabel: 'Live',
        toneClass: 'text-[#0f172a] bg-[#f8fafc] border-[#e2e8f0]',
      },
      {
        key: 'total-actions',
        kind: 'actions',
        label: 'Total Actions',
        value: totalActions.toLocaleString(),
        sublabel: 'Recorded audit actions',
        badgeLabel: 'Live',
        toneClass: 'text-[#0f172a] bg-[#f8fafc] border-[#e2e8f0]',
      },
    ];
  });
}
