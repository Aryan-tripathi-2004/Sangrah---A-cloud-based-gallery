import { Component, input, output, computed, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { BillingSettingsFormModel } from '../billing-settings-workspace.component';
import { resolveCurrencySymbol } from '../../../utils/billing-format.utils';

@Component({
  selector: 'app-settings-cost-controls',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, FormsModule],
  templateUrl: './settings-cost-controls.component.html',
})
export class SettingsCostControlsComponent {
  readonly form = input.required<BillingSettingsFormModel>();
  readonly isSaving = input<boolean>(false);
  readonly saveSuccess = input<boolean>(false);
  readonly currency = input<string>('INR');

  readonly saveRequested = output<void>();

  readonly currencySymbol = computed(() => resolveCurrencySymbol(this.currency()));
}
