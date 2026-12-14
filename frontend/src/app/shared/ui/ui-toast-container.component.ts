import { ChangeDetectionStrategy, Component, ElementRef, effect, inject, viewChildren } from '@angular/core';
import { CommonModule } from '@angular/common';
import { UiToastService, UiToast } from './toast.service';

@Component({
  selector: 'app-ui-toast-container',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './ui-toast-container.component.html',
})
export class UiToastContainerComponent {
  readonly toastService = inject(UiToastService);
  readonly toasts = this.toastService.toasts;
  readonly toastHosts = viewChildren<ElementRef<HTMLElement>>('toastHost');

  constructor() {
    effect(() => {
      const hasToasts = this.toasts().length > 0;
      const host = this.toastHosts()[0]?.nativeElement;
      if (!host) {
        return;
      }
      try {
        if (hasToasts && typeof host.showPopover === 'function' && !host.matches(':popover-open')) {
          host.showPopover();
        } else if (!hasToasts && typeof host.hidePopover === 'function' && host.matches(':popover-open')) {
          host.hidePopover();
        }
      } catch {
        // Fallback fixed container layout already visible
      }
    });
  }

  latestAnnouncement(): string {
    const items = this.toasts();
    if (!items.length) return '';
    const last = items[items.length - 1];
    return last.title ? `${last.title}: ${last.message}` : last.message;
  }

  containerClass(toast: UiToast): string {
    switch (toast.tone) {
      case 'error':
        return 'border-red-200';
      case 'warning':
        return 'border-amber-200';
      case 'success':
        return 'border-emerald-200';
      default:
        return 'border-slate-200';
    }
  }

  dotClass(toast: UiToast): string {
    switch (toast.tone) {
      case 'error':
        return 'bg-red-500';
      case 'warning':
        return 'bg-amber-500';
      case 'success':
        return 'bg-emerald-600';
      default:
        return 'bg-slate-900';
    }
  }

  triggerAction(toast: UiToast): void {
    toast.onAction?.();
    this.toastService.dismiss(toast.id);
  }
}
