import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OnDestroy,
  PLATFORM_ID,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { installDialogClosedByFallback } from '../../features/billing/utils/billing-format.utils';

interface OnboardingStep {
  title: string;
  description: string;
}

const ONBOARDING_STEPS: readonly OnboardingStep[] = [
  {
    title: 'Welcome to Sangrah',
    description: 'Store, share and relive your moments, your way in a calm distraction-free workspace.',
  },
  {
    title: 'Upload & Organize',
    description: 'Keep photos and videos up to 10 GB per file organized cleanly across Daily, Monthly, and Yearly timelines.',
  },
  {
    title: 'Create & Collaborate',
    description: 'Host Public, Protected, or Private events with guests, collaborators, and clear moderation controls.',
  },
  {
    title: 'Flexible & Secure',
    description: 'Pay only ₹0.033/GB-day (~₹1/GB-month) for active storage with instant cost guardrails and no lock-ins.',
  },
];

@Component({
  selector: 'app-onboarding-modal',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule],
  templateUrl: './onboarding-modal.component.html',
})
export class OnboardingModalComponent implements OnDestroy {
  private readonly isBrowser = isPlatformBrowser(inject(PLATFORM_ID));
  private cleanupFallback: (() => void) | null = null;

  readonly open = input<boolean>(false);
  readonly completed = output<void>();
  readonly dialogEl = viewChild<ElementRef<HTMLDialogElement>>('dialogEl');

  readonly steps = ONBOARDING_STEPS;
  readonly currentStep = signal<number>(0);

  constructor() {
    effect(() => {
      if (!this.isBrowser) return;
      const shouldOpen = this.open();
      if (shouldOpen) {
        this.currentStep.set(0);
      }
      queueMicrotask(() => {
        const dialog = this.dialogEl()?.nativeElement;
        if (!dialog) return;
        if (!this.cleanupFallback) {
          this.cleanupFallback = installDialogClosedByFallback(dialog);
        }
        if (shouldOpen && !dialog.open) {
          dialog.showModal();
        } else if (!shouldOpen && dialog.open) {
          dialog.close();
        }
      });
    });
  }

  nextStep(): void {
    if (this.currentStep() < this.steps.length - 1) {
      this.currentStep.update((n) => n + 1);
    } else {
      this.dismiss();
    }
  }

  dismiss(): void {
    this.dialogEl()?.nativeElement.close('done');
  }

  onDialogClose(): void {
    const dialog = this.dialogEl()?.nativeElement;
    if (dialog) dialog.returnValue = '';
    this.completed.emit();
  }

  ngOnDestroy(): void {
    this.cleanupFallback?.();
  }
}
