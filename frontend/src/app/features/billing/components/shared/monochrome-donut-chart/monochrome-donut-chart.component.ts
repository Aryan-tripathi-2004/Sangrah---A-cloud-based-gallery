import { Component, input, computed, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';

export interface DonutChartItem {
  key: string;
  label: string;
  value: number;
  color: string;
  rightText: string;
  subText: string;
  extraSubText?: string | null;
}

interface ComputedSegment extends DonutChartItem {
  strokeDasharray: string;
  strokeDashoffset: number;
}

@Component({
  selector: 'app-monochrome-donut-chart',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'flex flex-col flex-1 min-w-0' },
  imports: [CommonModule],
  templateUrl: './monochrome-donut-chart.component.html',
})
export class MonochromeDonutChartComponent {
  readonly circumference = 2 * Math.PI * 40;

  readonly title = input.required<string>();
  readonly iconPath = input<string>('');
  readonly centerPrimary = input<string>('');
  readonly centerSecondary = input<string>('');
  readonly ariaLabel = input<string>('Storage breakdown donut chart');
  readonly items = input.required<DonutChartItem[]>();

  readonly computedSegments = computed<ComputedSegment[]>(() => {
    const list = this.items();
    const total = list.reduce((sum, item) => sum + Math.max(0, item.value || 0), 0);
    if (total <= 0) {
      return [];
    }
    let accumulatedPct = 0;
    return list.map((item) => {
      const pct = Math.max(0, item.value || 0) / total;
      const strokeDasharray = `${pct * this.circumference} ${this.circumference}`;
      const strokeDashoffset = -accumulatedPct * this.circumference;
      accumulatedPct += pct;
      return { ...item, strokeDasharray, strokeDashoffset };
    });
  });
}
