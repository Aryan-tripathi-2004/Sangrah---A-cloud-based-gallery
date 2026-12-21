import { Injectable, inject, signal, PLATFORM_ID } from '@angular/core';
import { isPlatformBrowser, DOCUMENT } from '@angular/common';

export type ToastTone = 'success' | 'error' | 'warning' | 'info';

export interface UiToast {
  id: string;
  tone: ToastTone;
  title?: string;
  message: string;
  actionLabel?: string;
  onAction?: () => void;
  persistent?: boolean;
}

@Injectable({ providedIn: 'root' })
export class UiToastService {
  private readonly platformId = inject(PLATFORM_ID);
  private readonly document = inject(DOCUMENT);
  private readonly toastsSignal = signal<UiToast[]>([]);
  public readonly toasts = this.toastsSignal.asReadonly();

  private readonly timers = new Map<string, ReturnType<typeof setTimeout>>();

  show(toast: Omit<UiToast, 'id'>, durationMs = 5000): string {
    const id = `toast_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`;
    const entry: UiToast = { id, ...toast };
    this.toastsSignal.update((list) => [...list.slice(-3), entry]);

    if (isPlatformBrowser(this.platformId)) {
      this.announceToScreenReader(entry);
      if (!toast.persistent && durationMs > 0) {
        const handle = setTimeout(() => this.dismiss(id), durationMs);
        this.timers.set(id, handle);
      }
    }
    return id;
  }

  success(message: string, title?: string): string {
    return this.show({ tone: 'success', title, message });
  }

  error(message: string, title = 'Error'): string {
    return this.show({ tone: 'error', title, message }, 7000);
  }

  warning(message: string, title?: string): string {
    return this.show({ tone: 'warning', title, message }, 6000);
  }

  info(message: string, title?: string): string {
    return this.show({ tone: 'info', title, message });
  }

  pauseTimer(id: string): void {
    const existing = this.timers.get(id);
    if (existing) {
      clearTimeout(existing);
      this.timers.delete(id);
    }
  }

  resumeTimer(id: string, durationMs = 3500): void {
    if (!isPlatformBrowser(this.platformId)) return;
    const toast = this.toastsSignal().find((t) => t.id === id);
    if (!toast || toast.persistent) return;
    this.pauseTimer(id);
    const handle = setTimeout(() => this.dismiss(id), durationMs);
    this.timers.set(id, handle);
  }

  dismiss(id: string): void {
    this.pauseTimer(id);
    this.toastsSignal.update((list) => list.filter((t) => t.id !== id));
  }

  private announceToScreenReader(toast: UiToast): void {
    const text = toast.title ? `${toast.title}: ${toast.message}` : toast.message;
    const announcement = toast.actionLabel ? `${text} Actions available` : text;
    const nav = this.document as unknown as { ariaNotify?: (msg: string, opts?: { priority?: string }) => void };
    if (typeof nav?.ariaNotify === 'function') {
      nav.ariaNotify(announcement, { priority: toast.tone === 'error' ? 'high' : 'normal' });
    }
  }
}
