import { Component, input, computed, signal, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { formatBytes, formatCurrency, formatSignedBytes, resolveCurrencySymbol } from '../../../utils/billing-format.utils';

export type TrendChartMode = 'overview' | 'analytics';
export type AnalyticsMetricTab = 'STORAGE' | 'COST' | 'UPLOADS_DELETIONS' | 'FILES' | 'CONTRIBUTORS';

export interface UnifiedTrendPoint {
  date: string;
  timestamp?: string;
  uploadsBytes?: number;
  deletionsBytes?: number;
  cumulativeActiveStorageBytes?: number;
  activeStorageBytes?: number;
  estimatedDailyCost?: number;
  estimatedCost?: number;
  activeFileCount?: number;
}

interface ChartCoord {
  x: number;
  primaryY: number;
  costY: number;
  uploadHeight: number;
  deleteHeight: number;
  point: UnifiedTrendPoint;
}

export interface XAxisTick {
  x: number;
  pct: number;
  label: string;
  transformClass: string;
}

export interface TrendTooltipData {
  date: string;
  line1: string;
  line2?: string;
  line3?: string;
  x: number;
  y: number;
}

@Component({
  selector: 'app-storage-trend-chart',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block min-w-0 h-full' },
  imports: [CommonModule],
  templateUrl: './storage-trend-chart.component.html',
})
export class StorageTrendChartComponent {
  readonly Math = Math;

  readonly title = input<string>('Storage Growth & Cost Trend');
  readonly iconPath = input<string>('M7 12l3-3 3 3 4-4M8 21l4-4 4 4M3 4h18M4 4h16v12a1 1 0 01-1 1H5a1 1 0 01-1-1V4z');
  readonly currency = input<string>('INR');
  readonly points = input<UnifiedTrendPoint[] | null | undefined>([]);
  readonly mode = input<TrendChartMode>('overview');
  readonly analyticsTab = input<AnalyticsMetricTab>('STORAGE');

  readonly currencySymbol = computed(() => resolveCurrencySymbol(this.currency()));
  private readonly pointsSig = computed(() => this.points() || []);
  private readonly modeSig = computed(() => this.mode() || 'overview');
  private readonly tabSig = computed(() => this.analyticsTab() || 'STORAGE');

  readonly currentMode = this.modeSig;
  readonly currentTab = this.tabSig;
  readonly hoveredPoint = signal<TrendTooltipData | null>(null);

  readonly yAxisLeftLabel = computed<string>(() => {
    const mode = this.modeSig();
    if (mode === 'overview') return 'Y: Storage (GB)';
    const tab = this.tabSig();
    if (tab === 'COST') return `Y: Daily Cost (${this.currencySymbol()})`;
    if (tab === 'FILES') return 'Y: Active Files';
    if (tab === 'UPLOADS_DELETIONS') return 'Y: Volume';
    return 'Y: Storage (GB)';
  });

  readonly yAxisRightLabel = computed<string>(() => `Y: Daily Cost (${this.currencySymbol()})`);

  readonly chartMetrics = computed(() => {
    const curr = this.currencySymbol();
    const pts = this.pointsSig();
    const mode = this.modeSig();
    const tab = this.tabSig();
    const plotX0 = mode === 'overview' ? 48 : 50;
    const plotX1 = mode === 'overview' ? 452 : 478;
    const plotWidth = plotX1 - plotX0;
    const plotY0 = 18;
    const plotY1 = 168;
    const plotHeight = plotY1 - plotY0;

    if (pts.length === 0) {
      return {
        plotX0,
        plotX1,
        plotY0,
        plotY1,
        yLabelsLeft: mode === 'overview' ? ['32.0', '24.0', '16.0', '8.0', '0.0'] : ['100%', '75%', '50%', '25%', '0%'],
        yLabelsRight: [
          formatCurrency(0.4, curr),
          formatCurrency(0.3, curr),
          formatCurrency(0.2, curr),
          formatCurrency(0.1, curr),
          formatCurrency(0, curr),
        ],
        primaryPath: '',
        areaPath: '',
        costPath: '',
        coords: [] as ChartCoord[],
        xTicks: [] as XAxisTick[],
      };
    }

    if (mode === 'overview') {
      return this.buildOverviewMetrics(pts, plotX0, plotX1, plotWidth, plotY0, plotY1, plotHeight);
    }
    return this.buildAnalyticsMetrics(pts, tab, plotX0, plotX1, plotWidth, plotY0, plotY1, plotHeight);
  });

  setHoveredCoord(coord: ChartCoord): void {
    const mode = this.modeSig();
    const tab = this.tabSig();
    const pt = coord.point;

    if (mode === 'overview') {
      const activeBytes = pt.cumulativeActiveStorageBytes ?? pt.activeStorageBytes ?? 0;
      const cost = pt.estimatedDailyCost ?? pt.estimatedCost ?? 0;
      const net = (pt.uploadsBytes || 0) - (pt.deletionsBytes || 0);
      const sign = net >= 0 ? '+' : '-';
      this.hoveredPoint.set({
        date: pt.date,
        line1: `${sign}${formatBytes(Math.abs(net))} net`,
        line2: `Active: ${formatBytes(activeBytes)}`,
        line3: `Est. Cost: ${formatCurrency(cost, this.currencySymbol())}/day`,
        x: coord.x,
        y: coord.primaryY,
      });
      return;
    }

    const activeBytes = pt.activeStorageBytes ?? pt.cumulativeActiveStorageBytes ?? 0;
    const cost = pt.estimatedCost ?? pt.estimatedDailyCost ?? 0;
    let line1 = '';
    let line2 = '';
    let line3: string | undefined;
    if (tab === 'COST') {
      line1 = `Cost: ${formatCurrency(cost, this.currencySymbol())}/day`;
      line2 = `Active: ${formatBytes(activeBytes)}`;
    } else if (tab === 'FILES') {
      line1 = `Active Files: ${pt.activeFileCount || 0}`;
      line2 = `Storage: ${formatBytes(activeBytes)}`;
    } else if (tab === 'UPLOADS_DELETIONS') {
      const uploads = pt.uploadsBytes || 0;
      const deletions = pt.deletionsBytes || 0;
      line1 = `+Uploads: ${formatBytes(uploads)}`;
      line2 = `-Deletions: ${formatBytes(deletions)}`;
      line3 = `Net: ${formatSignedBytes(uploads - deletions)}`;
    } else {
      line1 = `Active: ${formatBytes(activeBytes)}`;
      line2 = `Daily Cost: ${formatCurrency(cost, this.currencySymbol())}/day`;
    }
    this.hoveredPoint.set({ date: pt.date, line1, line2, line3, x: coord.x, y: coord.primaryY });
  }

  clearHoveredCoord(): void {
    this.hoveredPoint.set(null);
  }

  curveStrokeColor(): string {
    if (this.modeSig() === 'overview') return '#18181b';
    const tab = this.tabSig();
    if (tab === 'COST') return '#9333ea';
    if (tab === 'FILES') return '#2563eb';
    return '#18181b';
  }

  private buildOverviewMetrics(
    pts: UnifiedTrendPoint[],
    plotX0: number,
    plotX1: number,
    plotWidth: number,
    plotY0: number,
    plotY1: number,
    plotHeight: number
  ) {
    const maxStorageBytes = Math.max(...pts.map(p => p.cumulativeActiveStorageBytes ?? p.activeStorageBytes ?? 0), 1024 * 1024);
    const ceilGB = Math.max(0.1, Math.ceil((maxStorageBytes / (1024 * 1024 * 1024)) * 1.25 * 10) / 10);
    const maxStorageCeilBytes = ceilGB * 1024 * 1024 * 1024;
    const maxCost = Math.max(...pts.map(p => p.estimatedDailyCost ?? p.estimatedCost ?? 0), 0.01);
    const ceilCost = Math.max(0.01, Math.ceil(maxCost * 1.25 * 100) / 100);
    const maxActivityBytes = Math.max(...pts.map(p => Math.max(p.uploadsBytes || 0, p.deletionsBytes || 0)), 1024 * 1024);

    const stepX = pts.length > 1 ? plotWidth / (pts.length - 1) : plotWidth / 2;
    const coords: ChartCoord[] = pts.map((p, idx) => {
      const x = pts.length === 1 ? plotX0 + plotWidth / 2 : plotX0 + idx * stepX;
      const active = p.cumulativeActiveStorageBytes ?? p.activeStorageBytes ?? 0;
      const cost = p.estimatedDailyCost ?? p.estimatedCost ?? 0;
      return {
        x,
        primaryY: plotY1 - Math.min(1, Math.max(0, active / maxStorageCeilBytes)) * plotHeight,
        costY: plotY1 - Math.min(1, Math.max(0, cost / ceilCost)) * plotHeight,
        uploadHeight: Math.min(1, (p.uploadsBytes || 0) / maxActivityBytes) * 40,
        deleteHeight: Math.min(1, (p.deletionsBytes || 0) / maxActivityBytes) * 25,
        point: p,
      };
    });

    const primaryPath = this.smoothPath(coords.map(c => ({ x: c.x, y: c.primaryY })));
    const costPath = this.smoothPath(coords.map(c => ({ x: c.x, y: c.costY })));
    const areaPath = primaryPath
      ? `${primaryPath} L ${coords[coords.length - 1].x} ${plotY1} L ${coords[0].x} ${plotY1} Z`
      : '';

    return {
      plotX0,
      plotX1,
      plotY0,
      plotY1,
      yLabelsLeft: [ceilGB.toFixed(1), (ceilGB * 0.75).toFixed(1), (ceilGB * 0.5).toFixed(1), (ceilGB * 0.25).toFixed(1), '0.0'],
      yLabelsRight: [
        formatCurrency(ceilCost, this.currencySymbol()),
        formatCurrency(ceilCost * 0.75, this.currencySymbol()),
        formatCurrency(ceilCost * 0.5, this.currencySymbol()),
        formatCurrency(ceilCost * 0.25, this.currencySymbol()),
        formatCurrency(0, this.currencySymbol()),
      ],
      primaryPath,
      areaPath,
      costPath,
      coords,
      xTicks: this.buildXAxisTicks(coords),
    };
  }

  private buildAnalyticsMetrics(
    pts: UnifiedTrendPoint[],
    tab: AnalyticsMetricTab,
    plotX0: number,
    plotX1: number,
    plotWidth: number,
    plotY0: number,
    plotY1: number,
    plotHeight: number
  ) {
    let maxVal = 1;
    let yLabelsLeft: string[] = [];

    if (tab === 'STORAGE' || tab === 'CONTRIBUTORS') {
      const maxBytes = Math.max(...pts.map(p => p.activeStorageBytes ?? p.cumulativeActiveStorageBytes ?? 0), 1024 * 1024);
      const ceilGB = Math.max(0.01, Math.ceil(Math.max(0.01, maxBytes / (1024 * 1024 * 1024)) * 1.2 * 10) / 10);
      maxVal = ceilGB * 1024 * 1024 * 1024;
      yLabelsLeft = [ceilGB.toFixed(1) + ' GB', (ceilGB * 0.75).toFixed(1) + ' GB', (ceilGB * 0.5).toFixed(1) + ' GB', (ceilGB * 0.25).toFixed(1) + ' GB', '0 GB'];
    } else if (tab === 'COST') {
      const ceilCost = Math.max(0.001, Math.ceil(Math.max(...pts.map(p => p.estimatedCost ?? p.estimatedDailyCost ?? 0), 0.001) * 1.25 * 1000) / 1000);
      maxVal = ceilCost;
      yLabelsLeft = [
        formatCurrency(ceilCost, this.currencySymbol()),
        formatCurrency(ceilCost * 0.75, this.currencySymbol()),
        formatCurrency(ceilCost * 0.5, this.currencySymbol()),
        formatCurrency(ceilCost * 0.25, this.currencySymbol()),
        formatCurrency(0, this.currencySymbol()),
      ];
    } else if (tab === 'FILES') {
      const ceilFiles = Math.max(5, Math.ceil(Math.max(...pts.map(p => p.activeFileCount || 0), 1) * 1.2));
      maxVal = ceilFiles;
      yLabelsLeft = [`${ceilFiles}`, `${Math.round(ceilFiles * 0.75)}`, `${Math.round(ceilFiles * 0.5)}`, `${Math.round(ceilFiles * 0.25)}`, '0'];
    } else {
      const maxAct = Math.max(...pts.map(p => Math.max(p.uploadsBytes || 0, p.deletionsBytes || 0)), 0);
      maxVal = maxAct > 0 ? Math.max(maxAct * 1.2, 1024) : 1024 * 1024;
      yLabelsLeft = [formatBytes(maxVal), formatBytes(maxVal * 0.75), formatBytes(maxVal * 0.5), formatBytes(maxVal * 0.25), '0 B'];
    }

    const stepX = pts.length > 1 ? plotWidth / (pts.length - 1) : plotWidth / 2;
    const coords: ChartCoord[] = pts.map((p, idx) => {
      const x = pts.length === 1 ? plotX0 + plotWidth / 2 : plotX0 + idx * stepX;
      const uploads = p.uploadsBytes || 0;
      const deletions = p.deletionsBytes || 0;
      const val = tab === 'COST'
        ? (p.estimatedCost ?? p.estimatedDailyCost ?? 0)
        : tab === 'FILES'
          ? (p.activeFileCount || 0)
          : tab === 'UPLOADS_DELETIONS'
            ? Math.max(uploads, deletions)
            : (p.activeStorageBytes ?? p.cumulativeActiveStorageBytes ?? 0);
      const rawUploadHeight = Math.min(1, uploads / maxVal) * plotHeight;
      const rawDeleteHeight = Math.min(1, deletions / maxVal) * plotHeight;
      return {
        x,
        primaryY: plotY1 - Math.min(1, Math.max(0, val / maxVal)) * plotHeight,
        costY: plotY1,
        uploadHeight: uploads > 0 ? Math.max(2, rawUploadHeight) : 0,
        deleteHeight: deletions > 0 ? Math.max(2, rawDeleteHeight) : 0,
        point: p,
      };
    });

    const primaryPath = this.smoothPath(coords.map(c => ({ x: c.x, y: c.primaryY })));
    const areaPath = primaryPath
      ? `${primaryPath} L ${coords[coords.length - 1].x} ${plotY1} L ${coords[0].x} ${plotY1} Z`
      : '';

    return {
      plotX0,
      plotX1,
      plotY0,
      plotY1,
      yLabelsLeft,
      yLabelsRight: [],
      primaryPath,
      areaPath,
      costPath: '',
      coords,
      xTicks: this.buildXAxisTicks(coords),
    };
  }

  private buildXAxisTicks(coords: ChartCoord[]): XAxisTick[] {
    const n = coords.length;
    if (n === 0) return [];
    if (n === 1) {
      return [{
        x: coords[0].x,
        pct: (coords[0].x / 500) * 100,
        label: this.formatShortAxisDate(coords[0].point),
        transformClass: '-translate-x-1/2',
      }];
    }

    const minSpacingSvgUnits = 58;
    const selectedIndices: number[] = [0];
    let lastX = coords[0].x;
    const targetSlots = Math.min(5, n - 1);
    const idealStep = Math.max(1, Math.floor((n - 1) / targetSlots));

    for (let i = idealStep; i < n - 1; i += idealStep) {
      const candidateX = coords[i].x;
      const distFromPrev = candidateX - lastX;
      const distFromEnd = coords[n - 1].x - candidateX;
      if (distFromPrev >= minSpacingSvgUnits && distFromEnd >= minSpacingSvgUnits * 0.85) {
        selectedIndices.push(i);
        lastX = candidateX;
      }
    }
    if (coords[n - 1].x - lastX >= 28) {
      selectedIndices.push(n - 1);
    } else if (selectedIndices.length > 1) {
      selectedIndices[selectedIndices.length - 1] = n - 1;
    }

    return selectedIndices.map((idx, tickIdx) => {
      const coord = coords[idx];
      const pct = (coord.x / 500) * 100;
      let transformClass = '-translate-x-1/2';
      if (tickIdx === 0 && pct < 6) {
        transformClass = 'translate-x-0';
      } else if (tickIdx === selectedIndices.length - 1 && pct > 94) {
        transformClass = '-translate-x-full';
      }
      return {
        x: coord.x,
        pct,
        label: this.formatShortAxisDate(coord.point),
        transformClass,
      };
    });
  }

  private formatShortAxisDate(pt: UnifiedTrendPoint): string {
    if (pt.timestamp) {
      const parsed = new Date(pt.timestamp);
      if (!Number.isNaN(parsed.getTime())) {
        return parsed.toLocaleDateString('en-US', { month: 'short', day: 'numeric', timeZone: 'UTC' });
      }
    }
    const raw = (pt.date || '').trim();
    const commaIdx = raw.indexOf(',');
    return commaIdx > 0 ? raw.slice(0, commaIdx) : raw;
  }

  private smoothPath(pts: Array<{ x: number; y: number }>): string {
    if (pts.length === 0) return '';
    let path = `M ${pts[0].x} ${pts[0].y}`;
    for (let i = 1; i < pts.length; i++) {
      const prev = pts[i - 1];
      const curr = pts[i];
      const midX = (prev.x + curr.x) / 2;
      path += ` C ${midX} ${prev.y}, ${midX} ${curr.y}, ${curr.x} ${curr.y}`;
    }
    return path;
  }
}
