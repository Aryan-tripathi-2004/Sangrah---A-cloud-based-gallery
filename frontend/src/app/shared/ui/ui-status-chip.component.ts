import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

@Component({
  selector: 'app-ui-status-chip',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './ui-status-chip.component.html',
})
export class UiStatusChipComponent {
  readonly label = input<string>('');
  readonly tone = input<'neutral' | 'dark' | 'success' | 'warning' | 'danger' | 'info'>('neutral');
  readonly showDot = input<boolean>(false);

  readonly chipClasses = computed(() => {
    const base = 'inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-medium border whitespace-nowrap';
    switch (this.tone()) {
      case 'dark':
        return `${base} bg-slate-900 text-white border-slate-900`;
      case 'success':
        return `${base} bg-emerald-50 text-emerald-700 border-emerald-200`;
      case 'warning':
        return `${base} bg-amber-50 text-amber-800 border-amber-200`;
      case 'danger':
        return `${base} bg-red-50 text-red-700 border-red-200`;
      case 'info':
        return `${base} bg-sky-50 text-sky-700 border-sky-200`;
      default:
        return `${base} bg-slate-100 text-slate-700 border-slate-200`;
    }
  });

  readonly dotClasses = computed(() => {
    switch (this.tone()) {
      case 'success':
        return 'bg-emerald-600';
      case 'warning':
        return 'bg-amber-500';
      case 'danger':
        return 'bg-red-500';
      case 'info':
        return 'bg-sky-500';
      case 'dark':
        return 'bg-white';
      default:
        return 'bg-slate-500';
    }
  });
}
