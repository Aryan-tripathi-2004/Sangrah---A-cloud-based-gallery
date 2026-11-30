import {
  Component,
  ElementRef,
  input,
  output,
  signal,
  computed,
  effect,
  untracked,
  viewChild,
  ChangeDetectionStrategy,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';

export interface DateRangeSelection {
  startDate: Date;
  endDate: Date;
  label: string;
  presetKey: 'THIS_MONTH' | 'LAST_MONTH' | 'LAST_3_MONTHS' | 'LAST_6_MONTHS' | 'LAST_1_YEAR' | 'ALL_TIME' | 'CUSTOM';
}

export function createDefaultDateRange(preset: DateRangeSelection['presetKey'] = 'THIS_MONTH', userCreatedAt?: string | Date | null): DateRangeSelection {
  const { startDate, endDate } = computePresetRange(preset, parseAccountCreatedDate(userCreatedAt));
  return {
    startDate,
    endDate,
    label: formatDateRangeLabel(preset, startDate, endDate),
    presetKey: preset,
  };
}

export function parseAccountCreatedDate(raw?: string | Date | null): Date {
  const now = new Date();
  if (!raw) {
    return new Date(now.getFullYear(), 0, 1, 0, 0, 0, 0);
  }
  const parsed = raw instanceof Date ? new Date(raw.getTime()) : new Date(raw);
  if (isNaN(parsed.getTime()) || parsed > now) {
    return new Date(now.getFullYear(), 0, 1, 0, 0, 0, 0);
  }
  return new Date(parsed.getFullYear(), parsed.getMonth(), parsed.getDate(), 0, 0, 0, 0);
}

function computePresetRange(preset: DateRangeSelection['presetKey'], accountCreatedDate: Date): { startDate: Date; endDate: Date } {
  const now = new Date();
  const endOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 23, 59, 59, 999);

  switch (preset) {
    case 'LAST_MONTH':
      return {
        startDate: new Date(now.getFullYear(), now.getMonth() - 1, 1, 0, 0, 0, 0),
        endDate: new Date(now.getFullYear(), now.getMonth(), 0, 23, 59, 59, 999),
      };
    case 'LAST_3_MONTHS':
      return {
        startDate: new Date(now.getFullYear(), now.getMonth() - 3, 1, 0, 0, 0, 0),
        endDate: endOfToday,
      };
    case 'LAST_6_MONTHS':
      return {
        startDate: new Date(now.getFullYear(), now.getMonth() - 6, 1, 0, 0, 0, 0),
        endDate: endOfToday,
      };
    case 'LAST_1_YEAR':
      return {
        startDate: new Date(now.getFullYear() - 1, now.getMonth(), 1, 0, 0, 0, 0),
        endDate: endOfToday,
      };
    case 'ALL_TIME':
      return {
        startDate: new Date(accountCreatedDate.getTime()),
        endDate: endOfToday,
      };
    case 'THIS_MONTH':
    default:
      return {
        startDate: new Date(now.getFullYear(), now.getMonth(), 1, 0, 0, 0, 0),
        endDate: new Date(now.getFullYear(), now.getMonth() + 1, 0, 23, 59, 59, 999),
      };
  }
}

function formatDateRangeLabel(preset: DateRangeSelection['presetKey'], start: Date, end: Date): string {
  const opt: Intl.DateTimeFormatOptions = { month: 'short', day: 'numeric', year: 'numeric' };
  if (preset === 'ALL_TIME') {
    return `All Time (Since ${start.toLocaleDateString('en-US', opt)})`;
  }
  return `${start.toLocaleDateString('en-US', opt)} – ${end.toLocaleDateString('en-US', opt)}`;
}

function calendarDayKey(d: Date): number {
  return d.getFullYear() * 10000 + d.getMonth() * 100 + d.getDate();
}

let nextPickerId = 0;

@Component({
  selector: 'app-date-range-picker',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, FormsModule],
  templateUrl: './date-range-picker.component.html',
})
export class DateRangePickerComponent {
  private readonly userCreatedAtSig = computed(() => this.userCreatedAt() ?? null);
  private readonly hasExplicitUserCreatedAt = computed(() => Boolean(this.userCreatedAt()));

  readonly popoverId = `date-range-popover-${++nextPickerId}`;
  readonly anchorName = `--date-range-anchor-${nextPickerId}`;
  readonly rangePopover = viewChild<ElementRef<HTMLElement>>('rangePopover');

  readonly initialPreset = input<DateRangeSelection['presetKey']>('THIS_MONTH');
  readonly value = input<DateRangeSelection | null | undefined>(undefined);
  readonly userCreatedAt = input<string | Date | null | undefined>(undefined);

  readonly rangeChange = output<DateRangeSelection>();

  readonly isOpen = signal<boolean>(false);
  readonly selectedPreset = signal<DateRangeSelection['presetKey']>('THIS_MONTH');
  readonly activeMode = signal<'DATE_RANGE' | 'MONTH_YEAR'>('DATE_RANGE');

  readonly accountCreatedDate = computed<Date>(() => parseAccountCreatedDate(this.userCreatedAtSig()));

  readonly availableYears = computed<number[]>(() => {
    const currentYear = new Date().getFullYear();
    const maxYear = Math.max(
      currentYear,
      this.currentMonthStart().getFullYear(),
      this.selectedEndDate().getFullYear()
    );
    const minYear = Math.min(
      currentYear,
      this.accountCreatedDate().getFullYear(),
      this.currentMonthStart().getFullYear(),
      this.selectedStartDate().getFullYear()
    );
    const years: number[] = [];
    for (let y = maxYear; y >= minYear; y--) {
      years.push(y);
    }
    return years;
  });

  // Calendar state
  readonly currentMonthStart = signal<Date>(new Date(new Date().getFullYear(), new Date().getMonth(), 1));
  readonly selectedStartDate = signal<Date>(new Date(new Date().getFullYear(), new Date().getMonth(), 1, 0, 0, 0, 0));
  readonly selectedEndDate = signal<Date>(new Date(new Date().getFullYear(), new Date().getMonth() + 1, 0, 23, 59, 59, 999));

  // Month & Year state
  readonly selectedYear = signal<number>(new Date().getFullYear());
  readonly selectedMonth = signal<number>(new Date().getMonth());

  readonly monthNames = [
    'January', 'February', 'March', 'April', 'May', 'June',
    'July', 'August', 'September', 'October', 'November', 'December',
  ];

  readonly currentLabel = computed(() =>
    formatDateRangeLabel(this.selectedPreset(), this.selectedStartDate(), this.selectedEndDate())
  );

  constructor() {
    effect(() => {
      const selection = this.value();
      if (!selection) return;
      untracked(() => {
        this.selectedPreset.set(selection.presetKey);
        this.selectedStartDate.set(new Date(selection.startDate));
        this.selectedEndDate.set(new Date(selection.endDate));
        this.currentMonthStart.set(new Date(selection.startDate.getFullYear(), selection.startDate.getMonth(), 1));
        this.selectedYear.set(selection.startDate.getFullYear());
        this.selectedMonth.set(selection.startDate.getMonth());
      });
    });

    effect(() => {
      const created = this.accountCreatedDate();
      if (this.hasExplicitUserCreatedAt() && this.selectedPreset() === 'ALL_TIME') {
        const currentStart = this.selectedStartDate();
        if (calendarDayKey(currentStart) !== calendarDayKey(created)) {
          const end = new Date(this.selectedEndDate());
          this.selectedStartDate.set(new Date(created.getTime()));
          this.rangeChange.emit({
            startDate: new Date(created.getTime()),
            endDate: end,
            label: formatDateRangeLabel('ALL_TIME', created, end),
            presetKey: 'ALL_TIME',
          });
        }
      }
    });
  }

  onPopoverToggle(event: Event): void {
    const newState = (event as unknown as { newState?: string }).newState;
    if (newState === 'open' || newState === 'closed') {
      this.isOpen.set(newState === 'open');
    }
  }

  close(): void {
    const el = this.rangePopover()?.nativeElement as (HTMLElement & { hidePopover?: () => void }) | undefined;
    if (el?.matches?.(':popover-open') && typeof el.hidePopover === 'function') {
      el.hidePopover();
    } else {
      this.isOpen.set(false);
    }
  }

  setPreset(preset: DateRangeSelection['presetKey']): void {
    this.selectedPreset.set(preset);
    const { startDate, endDate } = computePresetRange(preset, this.accountCreatedDate());
    this.selectedStartDate.set(startDate);
    this.selectedEndDate.set(endDate);
    this.currentMonthStart.set(new Date(startDate.getFullYear(), startDate.getMonth(), 1));
    this.selectedYear.set(startDate.getFullYear());
    this.selectedMonth.set(startDate.getMonth());
  }

  setMode(mode: 'DATE_RANGE' | 'MONTH_YEAR'): void {
    this.activeMode.set(mode);
  }

  jumpToCalendarMonthYear(year: number, month: number): void {
    const parsedYear = Number(year);
    const parsedMonth = Number(month);
    if (isNaN(parsedYear) || isNaN(parsedMonth)) return;
    this.selectedYear.set(parsedYear);
    this.selectedMonth.set(parsedMonth);
    this.currentMonthStart.set(new Date(parsedYear, parsedMonth, 1));
  }

  selectMonthYearCell(month: number): void {
    this.selectedMonth.set(month);
    this.applyMonthYear();
  }

  applyMonthYear(): void {
    const y = Number(this.selectedYear());
    const m = Number(this.selectedMonth());
    this.selectedStartDate.set(new Date(y, m, 1, 0, 0, 0, 0));
    this.selectedEndDate.set(new Date(y, m + 1, 0, 23, 59, 59, 999));
    this.currentMonthStart.set(new Date(y, m, 1));
    this.selectedPreset.set('CUSTOM');
  }

  prevMonth(): void {
    const d = this.currentMonthStart();
    const next = new Date(d.getFullYear(), d.getMonth() - 1, 1);
    this.currentMonthStart.set(next);
    this.selectedYear.set(next.getFullYear());
    this.selectedMonth.set(next.getMonth());
  }

  nextMonth(): void {
    const d = this.currentMonthStart();
    const next = new Date(d.getFullYear(), d.getMonth() + 1, 1);
    this.currentMonthStart.set(next);
    this.selectedYear.set(next.getFullYear());
    this.selectedMonth.set(next.getMonth());
  }

  getLeadingBlankDays(year: number, month: number): number[] {
    const firstWeekday = new Date(year, month, 1).getDay();
    return Array.from({ length: firstWeekday }, (_, idx) => idx);
  }

  getDaysInMonth(year: number, month: number): Date[] {
    const days: Date[] = [];
    const date = new Date(year, month, 1);
    while (date.getMonth() === month) {
      days.push(new Date(date));
      date.setDate(date.getDate() + 1);
    }
    return days;
  }

  selectDay(d: Date): void {
    this.selectedPreset.set('CUSTOM');
    const dayStart = new Date(d.getFullYear(), d.getMonth(), d.getDate(), 0, 0, 0, 0);
    const dayEnd = new Date(d.getFullYear(), d.getMonth(), d.getDate(), 23, 59, 59, 999);
    const startKey = calendarDayKey(this.selectedStartDate());
    const endKey = calendarDayKey(this.selectedEndDate());
    const clickedKey = calendarDayKey(d);

    if (startKey !== endKey) {
      this.selectedStartDate.set(dayStart);
      this.selectedEndDate.set(dayEnd);
    } else if (clickedKey < startKey) {
      this.selectedStartDate.set(dayStart);
    } else {
      this.selectedEndDate.set(dayEnd);
    }
  }

  isDaySelected(d: Date): boolean {
    const k = calendarDayKey(d);
    return k === calendarDayKey(this.selectedStartDate()) || k === calendarDayKey(this.selectedEndDate());
  }

  isDayInRange(d: Date): boolean {
    const k = calendarDayKey(d);
    return k > calendarDayKey(this.selectedStartDate()) && k < calendarDayKey(this.selectedEndDate());
  }

  clear(): void {
    this.setPreset(this.initialPreset() || 'THIS_MONTH');
    this.apply();
  }

  apply(): void {
    if (this.activeMode() === 'MONTH_YEAR') {
      this.applyMonthYear();
    }
    this.close();
    this.rangeChange.emit({
      startDate: new Date(this.selectedStartDate()),
      endDate: new Date(this.selectedEndDate()),
      label: this.currentLabel(),
      presetKey: this.selectedPreset(),
    });
  }
}
