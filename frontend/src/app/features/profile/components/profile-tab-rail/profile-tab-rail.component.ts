import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

export type ProfileTab = 'events' | 'media' | 'saved';

export interface ProfileTabDefinition {
  readonly id: ProfileTab;
  readonly label: string;
}

export const PROFILE_TABS: readonly ProfileTabDefinition[] = [
  { id: 'events', label: 'Events' },
  { id: 'media', label: 'Media' },
  { id: 'saved', label: 'Saved' },
];

export const PROFILE_FAB_LABELS: Record<ProfileTab, string> = {
  events: 'Create New Event',
  media: 'Upload Media',
  saved: 'Browse Events',
};

export function getProfileFabLabel(tab: ProfileTab): string {
  return PROFILE_FAB_LABELS[tab];
}

@Component({
  selector: 'app-profile-tab-rail',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'block lg:h-full' },
  templateUrl: './profile-tab-rail.component.html',
})
export class ProfileTabRailComponent {
  readonly activeTab = input<ProfileTab>('events');
  readonly variant = input<'vertical' | 'horizontal'>('vertical');

  readonly tabChange = output<ProfileTab>();
  readonly fabClicked = output<void>();

  readonly tabs = PROFILE_TABS;
  readonly fabLabel = computed(() => getProfileFabLabel(this.activeTab()));
}
