import { Component, inject, ChangeDetectionStrategy } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { Router } from '@angular/router';

import { AuthService } from '../../../core/auth/auth.service';
import { Logo } from '../../../shared/logo/logo';

/** Shown when a signed-in user reaches an area their role does not cover (FR-01). */
@Component({
  selector: 'app-forbidden',
  imports: [MatButtonModule, MatCardModule, Logo],
  templateUrl: './forbidden.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: '../../auth/auth-page.scss',
})
export class Forbidden {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  readonly role = this.auth.role;

  goHome(): void {
    void this.router.navigateByUrl(this.auth.homeRouteFor(this.auth.role()));
  }
}
