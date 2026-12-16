import { BreakpointObserver } from '@angular/cdk/layout';
import {
  Component,
  DestroyRef,
  OnInit,
  ViewEncapsulation,
  computed,
  effect,
  inject,
  signal,
  ChangeDetectionStrategy,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatMenuModule } from '@angular/material/menu';
import {
  ActivatedRoute,
  NavigationEnd,
  Router,
  RouterLink,
  RouterLinkActive,
  RouterOutlet,
} from '@angular/router';
import { filter, map } from 'rxjs';

import { AccountService } from '../../../core/auth/account.service';
import { AuthService } from '../../../core/auth/auth.service';
import { ThemeService } from '../../../core/theme/theme.service';
import { ChangePasswordDialog } from '../../../layout/change-password-dialog/change-password-dialog';
import { ProfileDialog } from '../../../layout/profile-dialog/profile-dialog';
import { PRIORITY_LABELS } from '../controller.models';
import { FreshdeskStatusService } from '../freshdesk-status.service';
import { JobCountsService } from '../job-counts.service';
import { IncidentAlert, NewIncidentNotifierService } from '../new-incident-notifier.service';
import { InstallButton } from '../../../shared/install-button/install-button';
import { Logo } from '../../../shared/logo/logo';

/** "synced just now" / "synced 4 min ago" — coarse on purpose; the status is re-read every 30s. */
function ago(iso: string): string {
  const seconds = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 1000));
  if (seconds < 60) {
    return 'synced just now';
  }
  const minutes = Math.round(seconds / 60);
  return minutes < 60 ? `synced ${minutes} min ago` : 'synced over an hour ago';
}

/**
 * Owns the controller dashboard's own frame — sidebar, header and the routed screen
 * underneath — the same reasoning as `AdminShell`: CONTROLLER is the only role that reaches
 * this section, so it gets a purpose-built shell rather than sharing chrome built for a
 * multi-role product surface (see the design mockup, "TechConnect Controller Dashboard").
 */
@Component({
  selector: 'app-controller-shell',
  encapsulation: ViewEncapsulation.None,
  imports: [
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    MatDialogModule,
    MatMenuModule,
    Logo,
    InstallButton,
  ],
  templateUrl: './controller-shell.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './controller-shell.scss',
})
export class ControllerShell implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly account = inject(AccountService);
  private readonly dialog = inject(MatDialog);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly breakpointObserver = inject(BreakpointObserver);
  private readonly themeService = inject(ThemeService);
  private readonly destroyRef = inject(DestroyRef);
  readonly notifier = inject(NewIncidentNotifierService);
  private readonly freshdesk = inject(FreshdeskStatusService);
  private readonly jobCounts = inject(JobCountsService);

  readonly priorityLabels = PRIORITY_LABELS;

  readonly theme = this.themeService.theme;

  toggleTheme(): void {
    this.themeService.toggle();
  }

  private static readonly HANDSET_QUERY = '(max-width: 899px)';

  readonly isHandset = toSignal(
    this.breakpointObserver
      .observe(ControllerShell.HANDSET_QUERY)
      .pipe(map((result) => result.matches)),
    { initialValue: this.breakpointObserver.isMatched(ControllerShell.HANDSET_QUERY) },
  );

  readonly sidebarOpen = signal(!this.isHandset());

  constructor() {
    effect(() => {
      this.sidebarOpen.set(!this.isHandset());
    });
  }

  readonly displayName = this.auth.displayName;
  readonly role = this.auth.role;

  readonly initials = computed(() => {
    const name = this.displayName();
    if (!name) {
      return '';
    }
    const parts = name.trim().split(/\s+/);
    const first = parts[0]?.[0] ?? '';
    const last = parts.length > 1 ? (parts[parts.length - 1]?.[0] ?? '') : '';
    return (first + last).toUpperCase();
  });

  /** New-incident count badges the "Incident queue" nav entry, matching the design mockup —
   * sourced live from `notifier`, the same poll that drives the toast alerts below. */
  readonly newCount = this.notifier.newCount;
  /** Jobs being worked, and reports waiting for sign-off, for the sidebar badges. */
  readonly activeJobs = computed(() => this.jobCounts.counts()?.active || null);
  readonly reviewJobs = computed(() => this.jobCounts.counts()?.review || null);

  private readonly currentUrl = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof NavigationEnd),
      map((event) => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );

  readonly heading = computed(() => {
    this.currentUrl();
    let current = this.route.snapshot;
    while (current.firstChild) {
      current = current.firstChild;
    }
    return (current.data['heading'] as string | undefined) ?? 'Dispatch';
  });

  /** Where the header badge's colour and wording come from — read from the backend, never
   * assumed: a badge claiming a live sync nobody has built would be worse than none. */
  readonly freshdeskState = computed<'live' | 'simulated' | 'off' | 'unknown'>(() => {
    const status = this.freshdesk.status();
    if (!status) {
      return 'unknown';
    }
    if (status.mode === 'NOT_CONNECTED') {
      return 'off';
    }
    return status.lastError ? 'off' : status.mode === 'SIMULATED' ? 'simulated' : 'live';
  });

  readonly freshdeskLabel = computed(() => {
    const status = this.freshdesk.status();
    if (!status) {
      return 'Checking Freshdesk…';
    }
    if (status.mode === 'NOT_CONNECTED') {
      return 'Freshdesk not connected';
    }
    if (status.lastError) {
      return 'Freshdesk sync problem';
    }
    const name = status.mode === 'SIMULATED' ? 'Freshdesk simulated' : 'Freshdesk sync live';
    const label = status.lastSuccessAt ? `${name} · ${ago(status.lastSuccessAt)}` : name;
    // Writing to the real tickets is the one thing worth always having in view.
    return status.pushMode === 'LIVE' ? `${label} · updates live` : label;
  });

  /** Hover text: whether TechConnect's updates reach the Freshdesk tickets or are only shown. */
  readonly freshdeskPushTitle = computed(() => {
    switch (this.freshdesk.status()?.pushMode) {
      case 'LIVE':
        return 'Ticket updates are sent to Freshdesk';
      case 'DEMO':
        return 'Ticket updates are demo: shown on each ticket, never sent to Freshdesk';
      case 'OFF':
        return 'Ticket updates to Freshdesk are off';
      default:
        return null;
    }
  });

  ngOnInit(): void {
    // A stored token can still be signed and unexpired yet already revoked by the backend —
    // confirm the session once here so a dead one lands on the login screen immediately.
    this.account.me().subscribe({ error: () => undefined });
    this.notifier.start(this.destroyRef);
    this.freshdesk.start(this.destroyRef);
    this.jobCounts.start(this.destroyRef);
  }

  /** Sends the Controller to the queue with this incident selected — new incidents always
   * still need a look before dispatching, so this stops short of the dispatch form itself. */
  openAlert(alert: IncidentAlert): void {
    this.notifier.dismiss(alert.id);
    void this.router.navigate(['/incidents/queue'], {
      queryParams: { selected: alert.incident.id },
    });
  }

  dismissAlert(event: Event, id: string): void {
    event.stopPropagation();
    this.notifier.dismiss(id);
  }

  alertPriorityClass(alert: IncidentAlert): string {
    switch (alert.incident.priority) {
      case 'HIGH':
        return 'controller-pill controller-pill--high';
      case 'MEDIUM':
        return 'controller-pill controller-pill--medium';
      default:
        return 'controller-pill controller-pill--low';
    }
  }

  toggleSidebar(): void {
    this.sidebarOpen.update((open) => !open);
  }

  closeSidebarOnHandset(): void {
    if (this.isHandset()) {
      this.sidebarOpen.set(false);
    }
  }

  editProfile(): void {
    this.dialog.open(ProfileDialog, {
      width: '30rem',
      maxWidth: '94vw',
      panelClass: ['tc-dialog-panel', 'pd-dialog-panel'],
    });
  }

  changePassword(): void {
    this.dialog.open(ChangePasswordDialog, {
      width: '26rem',
      maxWidth: '94vw',
      panelClass: ['tc-dialog-panel', 'cpd-dialog-panel'],
    });
  }

  logout(): void {
    this.auth.logout();
  }
}
