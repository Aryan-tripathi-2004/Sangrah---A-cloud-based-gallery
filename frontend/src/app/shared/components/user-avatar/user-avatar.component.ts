import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { GalleryApiService } from '../../../core/api/services/gallery-api.service';

export type AvatarSize = 'xs' | 'sm' | 'md' | 'lg' | 'xl' | '2xl';
export type AvatarTone = 'dark' | 'light' | 'slate' | 'indigo';

const SIZE_CLASS_MAP: Record<AvatarSize, string> = {
  xs: 'w-5 h-5 text-[9px]',
  sm: 'w-7 h-7 text-[10px]',
  md: 'w-8 h-8 text-xs',
  lg: 'w-10 h-10 text-sm',
  xl: 'w-14 h-14 text-lg',
  '2xl': 'w-28 h-28 text-3xl',
};

const PIXEL_SIZE_MAP: Record<AvatarSize, number> = {
  xs: 20,
  sm: 28,
  md: 32,
  lg: 40,
  xl: 56,
  '2xl': 112,
};

const TONE_CLASS_MAP: Record<AvatarTone, string> = {
  dark: 'bg-zinc-900 text-white ring-1 ring-zinc-200',
  light: 'bg-zinc-200 text-zinc-700 ring-1 ring-zinc-200',
  slate: 'bg-slate-200 dark:bg-slate-700 text-slate-700 dark:text-slate-200 ring-1 ring-slate-300 dark:ring-slate-600',
  indigo: 'bg-gradient-to-tr from-blue-600 to-indigo-600 text-white ring-1 ring-indigo-500/40',
};

/**
 * Reusable standalone user avatar component displaying an authenticated profile image
 * with automatic URL-keyed fallback to clean first-and-last-name initials.
 */
@Component({
  selector: 'app-user-avatar',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './user-avatar.component.html',
})
export class UserAvatarComponent {
  private readonly galleryApi = inject(GalleryApiService);

  readonly name = input<string | null | undefined>('User');
  readonly avatarUrl = input<string | null | undefined>(null);
  readonly size = input<AvatarSize>('sm');
  readonly tone = input<AvatarTone>('dark');
  readonly decorative = input<boolean>(false);

  private readonly failedUrls = signal<Set<string>>(new Set<string>());

  readonly effectiveName = computed(() => this.name()?.trim() || 'User');

  readonly resolvedUrl = computed(() => this.galleryApi.getAvatarUrl(this.avatarUrl()));

  readonly canRenderImage = computed(() => {
    const url = this.resolvedUrl();
    return !!url && !this.failedUrls().has(url);
  });

  readonly initials = computed(() => UserAvatarComponent.computeInitials(this.effectiveName()));

  readonly wrapperClasses = computed(() => {
    const sizeCls = SIZE_CLASS_MAP[this.size()];
    const toneCls = TONE_CLASS_MAP[this.tone()];
    return `${sizeCls} ${toneCls} rounded-full font-bold flex items-center justify-center shrink-0 overflow-hidden uppercase select-none shadow-2xs`;
  });

  readonly pixelSize = computed(() => PIXEL_SIZE_MAP[this.size()]);

  onImageError(url: string): void {
    const next = new Set(this.failedUrls());
    next.add(url);
    this.failedUrls.set(next);
  }

  static computeInitials(rawName?: string | null): string {
    if (!rawName || !rawName.trim()) {
      return 'U';
    }
    let clean = rawName.trim();
    if (clean.includes('@')) {
      clean = clean.split('@')[0].replace(/[._-]+/g, ' ').trim();
    }
    const parts = clean.split(/\s+/).filter(Boolean);
    if (parts.length === 0) {
      return 'U';
    }
    if (parts.length === 1) {
      return parts[0].substring(0, Math.min(2, parts[0].length)).toUpperCase();
    }
    return (parts[0].charAt(0) + parts[parts.length - 1].charAt(0)).toUpperCase();
  }
}
