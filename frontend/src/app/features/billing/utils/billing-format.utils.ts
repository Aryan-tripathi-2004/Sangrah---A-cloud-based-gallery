export function formatBytes(bytes: number | null | undefined): string {
  if (!bytes || bytes <= 0) return '0 B';
  const k = 1024;
  const sizes = ['B', 'KB', 'MB', 'GB', 'TB'];
  const i = Math.min(sizes.length - 1, Math.floor(Math.log(bytes) / Math.log(k)));
  return parseFloat((bytes / Math.pow(k, i)).toFixed(1)) + ' ' + sizes[i];
}

export function formatSignedBytes(bytes: number | null | undefined): string {
  if (!bytes || bytes === 0) return '0 B';
  const prefix = bytes > 0 ? '+' : '-';
  return prefix + formatBytes(Math.abs(bytes));
}

export type TrendDirection = 'up' | 'down' | 'flat';

export interface SignedPercentMeta {
  readonly numericValue: number;
  readonly direction: TrendDirection;
  readonly arrow: '↑' | '↓' | '';
  readonly formatted: string;
  readonly formattedWithArrow: string;
}

/**
 * Normalizes a signed percentage change into deterministic direction, arrow,
 * and single-sign display text (preventing artifacts such as `+-97.8%` or `-0%`).
 */
export function describeSignedPercent(value: number | null | undefined): SignedPercentMeta {
  const numeric = typeof value === 'number' && Number.isFinite(value) ? value : 0;
  const rounded = Math.round(numeric * 10) / 10;
  if (Object.is(rounded, -0) || rounded === 0) {
    return {
      numericValue: 0,
      direction: 'flat',
      arrow: '',
      formatted: '0%',
      formattedWithArrow: '0%',
    };
  }
  const absText = Math.abs(rounded).toString();
  if (rounded > 0) {
    return {
      numericValue: rounded,
      direction: 'up',
      arrow: '↑',
      formatted: `+${absText}%`,
      formattedWithArrow: `↑ +${absText}%`,
    };
  }
  return {
    numericValue: rounded,
    direction: 'down',
    arrow: '↓',
    formatted: `-${absText}%`,
    formattedWithArrow: `↓ -${absText}%`,
  };
}

export function resolveCurrencySymbol(currencyOrSymbol?: string | null): string {
  if (!currencyOrSymbol) return '₹';
  const normalized = currencyOrSymbol.trim();
  if (normalized.toUpperCase() === 'USD' || normalized === '$') return '$';
  if (normalized.toUpperCase() === 'INR' || normalized === '₹') return '₹';
  return normalized;
}

export function formatCurrency(amount: number | null | undefined, currencyOrSymbol: string | null | undefined = '₹'): string {
  const symbol = resolveCurrencySymbol(currencyOrSymbol);
  if (amount === undefined || amount === null || isNaN(amount) || amount === 0) return `${symbol}0.00`;
  if (Math.abs(amount) < 0.01) {
    return symbol + amount.toFixed(4).replace(/\.?0+$/, '');
  }
  return symbol + amount.toFixed(2);
}

export function formatDailyCost(amount: number | null | undefined, currencyOrSymbol: string | null | undefined = '₹'): string {
  const symbol = resolveCurrencySymbol(currencyOrSymbol);
  if (amount == null || amount <= 0) return `${symbol}0.00`;
  if (Math.abs(amount) < 0.01) {
    return symbol + amount.toFixed(4).replace(/\.?0+$/, '');
  }
  return symbol + amount.toFixed(3);
}

export function formatRatePerGbDay(rate: number | null | undefined, currencyOrSymbol: string | null | undefined = '₹'): string {
  const symbol = resolveCurrencySymbol(currencyOrSymbol);
  const value = rate != null && rate > 0 ? rate : 0.0333333333;
  return `${symbol}${value.toFixed(3)} / GB-day`;
}

export function formatRatePerGbMonth(rate: number | null | undefined, currencyOrSymbol: string | null | undefined = '₹'): string {
  const symbol = resolveCurrencySymbol(currencyOrSymbol);
  const daily = rate != null && rate > 0 ? rate : 0.0333333333;
  return `${symbol}${(daily * 30).toFixed(2)} / GB-mo`;
}

import { environment } from '../../../../environments/environment';

export function resolveBillingErrorMessage(err: unknown, fallback: string): string {
  if (err && typeof err === 'object') {
    const record = err as { error?: { detail?: string; message?: string }; detail?: string; message?: string };
    const candidate = record.detail || record.error?.detail || record.error?.message || record.message;
    if (typeof candidate === 'string' && candidate.trim().length > 0) {
      return candidate.trim();
    }
  }
  return fallback;
}

export function getMediaUrl(
  id: string | null | undefined,
  token?: string | null,
  apiBaseUrl: string = environment.apiUrl
): string {
  if (!id) return '';
  const base = `${apiBaseUrl}/api/v1/media/${id}?raw=true`;
  return token ? `${base}&token=${encodeURIComponent(token)}` : base;
}

export function installDialogClosedByFallback(dialog: HTMLDialogElement): () => void {
  if (typeof HTMLDialogElement === 'undefined' || 'closedBy' in HTMLDialogElement.prototype) {
    return () => {};
  }
  const outside = (e: PointerEvent) => {
    const r = dialog.getBoundingClientRect();
    return e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom;
  };
  let pressedOutside = false;
  const onDown = (e: PointerEvent) => { pressedOutside = outside(e); };
  const onUp = (e: PointerEvent) => {
    if (pressedOutside && outside(e)) {
      closeNativeDialog(dialog);
    }
    pressedOutside = false;
  };
  dialog.addEventListener('pointerdown', onDown);
  dialog.addEventListener('pointerup', onUp);
  return () => {
    dialog.removeEventListener('pointerdown', onDown);
    dialog.removeEventListener('pointerup', onUp);
  };
}

/**
 * Synchronizes a `<dialog>` element's top-layer modal open state safely across
 * real browsers, SSR, and DOM test environments (e.g. JSDOM without `showModal`).
 */
export function syncModalDialogState(dialog: HTMLDialogElement, shouldOpen: boolean): void {
  if (shouldOpen && !dialog.open) {
    dialog.returnValue = '';
    if (typeof dialog.showModal === 'function') {
      dialog.showModal();
    } else {
      dialog.setAttribute('open', '');
    }
  } else if (!shouldOpen && dialog.open) {
    closeNativeDialog(dialog);
  }
}

export function closeNativeDialog(dialog?: HTMLDialogElement | null): void {
  if (!dialog?.open) return;
  if (typeof dialog.close === 'function') {
    dialog.close();
  } else {
    dialog.removeAttribute('open');
    dialog.dispatchEvent(new Event('close'));
  }
}
