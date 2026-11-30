import { Component, input, output, ChangeDetectionStrategy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { BillingSettingsFormModel } from '../billing-settings-workspace.component';

@Component({
  selector: 'app-settings-invoice-preferences',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, FormsModule],
  templateUrl: './settings-invoice-preferences.component.html',
})
export class SettingsInvoicePreferencesComponent {
  readonly form = input.required<BillingSettingsFormModel>();
  readonly isSaving = input<boolean>(false);
  readonly saveSuccess = input<boolean>(false);

  readonly saveRequested = output<void>();
}
