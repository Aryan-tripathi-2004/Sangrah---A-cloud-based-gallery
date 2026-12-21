import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { LayoutComponent } from '../layout/layout.component';

@Component({
  selector: 'app-not-found',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LayoutComponent],
  templateUrl: './not-found.component.html',
})
export class NotFoundComponent {
  readonly isAuthenticated = inject(AuthService).isAuthenticated;
}
