import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  PLATFORM_ID,
  inject,
  signal,
} from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { extractErrorMessage } from '../../core/errors/api-error.model';
import { LayoutComponent } from '../../shared/layout/layout.component';
import { UiToastService } from '../../shared/ui/toast.service';
import { EventService } from './event.service';

interface ShowcaseSlide {
  badge: string;
  headline: string;
  subline: string;
  gradient: string;
}

@Component({
  selector: 'app-event-create',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, RouterLink, LayoutComponent],
  templateUrl: './event-create.component.html',
})
export class EventCreateComponent {
  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);
  private readonly eventService = inject(EventService);
  private readonly toast = inject(UiToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));

  readonly eventForm: FormGroup = this.fb.group({
    title: ['', [Validators.required, Validators.maxLength(120)]],
    description: ['', [Validators.maxLength(1000)]],
    eventDate: [''],
    visibility: ['PROTECTED', Validators.required],
    moderationEnabled: [true],
  });

  readonly slides: ShowcaseSlide[] = [
    {
      badge: 'Shared Event Space',
      headline: 'Create an Event',
      subline: 'Bring your memories together in a shared space with simple access control.',
      gradient: 'from-slate-900 via-slate-800 to-neutral-900',
    },
    {
      badge: 'Flexible Access Control',
      headline: 'Public, Protected, or Private',
      subline: 'Share open albums, review incoming requests, or lock memories strictly to invitees.',
      gradient: 'from-neutral-900 via-slate-900 to-zinc-800',
    },
    {
      badge: 'Built for Moderation',
      headline: 'Curate Every Upload',
      subline: 'Approve submissions before guests see them and promote trusted helpers anytime.',
      gradient: 'from-zinc-900 via-slate-900 to-slate-800',
    },
  ];

  readonly activeSlide = signal(0);
  readonly isSubmitting = signal(false);
  readonly errorMessage = signal('');
  readonly coverPreviewUrl = signal<string | null>(null);
  readonly selectedCoverFile = signal<File | null>(null);
  readonly selectedCoverName = signal('');

  constructor() {
    if (this.isBrowser) {
      const timer = setInterval(() => {
        this.activeSlide.update((idx) => (idx + 1) % this.slides.length);
      }, 6000);
      this.destroyRef.onDestroy(() => clearInterval(timer));
    }
    this.destroyRef.onDestroy(() => this.revokePreviewUrl());
  }

  selectSlide(index: number): void {
    this.activeSlide.set(index);
  }

  onCoverImageSelected(event: globalThis.Event): void {
    const input = event.target as HTMLInputElement;
    if (!input.files || input.files.length === 0) {
      this.clearCover();
      return;
    }
    const file = input.files[0];
    if (!file.type.startsWith('image/')) {
      this.toast.warning('Please select a JPG, PNG, or WEBP image for the event cover.');
      return;
    }
    this.revokePreviewUrl();
    this.selectedCoverFile.set(file);
    this.selectedCoverName.set(file.name);
    if (this.isBrowser) {
      this.coverPreviewUrl.set(URL.createObjectURL(file));
    }
  }

  clearCover(): void {
    this.revokePreviewUrl();
    this.selectedCoverFile.set(null);
    this.selectedCoverName.set('');
    this.coverPreviewUrl.set(null);
  }

  setVisibility(value: 'PUBLIC' | 'PROTECTED' | 'PRIVATE'): void {
    this.eventForm.patchValue({ visibility: value });
  }

  onSubmit(): void {
    if (this.eventForm.invalid) {
      this.eventForm.markAllAsTouched();
      return;
    }

    this.isSubmitting.set(true);
    this.errorMessage.set('');

    const raw = this.eventForm.getRawValue();
    const trimmedDesc = (raw.description || '').trim();
    const trimmedDate = (raw.eventDate || '').trim();

    const eventDetails = {
      title: (raw.title || '').trim(),
      description: trimmedDesc ? trimmedDesc : null,
      eventDate: trimmedDate ? trimmedDate : null,
      visibility: raw.visibility,
      moderationEnabled: Boolean(raw.moderationEnabled),
    };

    const formData = new FormData();
    formData.append('eventDetails', new Blob([JSON.stringify(eventDetails)], { type: 'application/json' }));

    const cover = this.selectedCoverFile();
    if (cover) {
      formData.append('coverMedia', cover);
    }

    this.eventService
      .createEvent(formData)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (created) => {
          this.isSubmitting.set(false);
          this.toast.success('Your event is ready to share.', 'Event Created');
          this.router.navigate(['/events', created.id]);
        },
        error: (err) => {
          this.isSubmitting.set(false);
          const msg = extractErrorMessage(err, 'Failed to create event');
          this.errorMessage.set(msg);
          this.toast.error(msg, 'Could Not Create Event');
        },
      });
  }

  private revokePreviewUrl(): void {
    const url = this.coverPreviewUrl();
    if (url && this.isBrowser) {
      URL.revokeObjectURL(url);
    }
  }
}
