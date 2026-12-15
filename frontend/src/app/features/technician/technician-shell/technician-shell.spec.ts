import { provideZonelessChangeDetection, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { AccountService } from '../../../core/auth/account.service';
import { AuthService } from '../../../core/auth/auth.service';
import { TechnicianAlertsService } from '../alerts/technician-alerts.service';
import { JobAlertsService } from '../job-alerts/job-alerts.service';
import { JobSyncService } from '../offline/job-sync.service';
import { TechnicianShell } from './technician-shell';

describe('TechnicianShell', () => {
  let logout: ReturnType<typeof vi.fn>;
  let open: ReturnType<typeof vi.fn>;
  const unread = signal(0);

  function setup(): ComponentFixture<TechnicianShell> {
    logout = vi.fn();
    open = vi.fn();
    TestBed.configureTestingModule({
      imports: [TechnicianShell],
      providers: [
        provideZonelessChangeDetection(),
        provideRouter([]),
        { provide: AuthService, useValue: { displayName: signal('Thandi Mokoena'), logout } },
        { provide: AccountService, useValue: { me: () => of({}) } },
        { provide: MatDialog, useValue: { open } },
        {
          provide: JobAlertsService,
          useValue: { start: vi.fn(), beforeSignOut: () => Promise.resolve() },
        },
        { provide: TechnicianAlertsService, useValue: { unread, watch: () => of(null) } },
      ],
    });
    const fixture = TestBed.createComponent(TechnicianShell);
    fixture.detectChanges();
    return fixture;
  }

  it('has the account in the rail, not the header, like the other portals', () => {
    const el = setup().nativeElement as HTMLElement;

    const account = el.querySelector('.controller-shell-sidebar .controller-shell-user');
    expect(account?.getAttribute('aria-label')).toBe('Account menu for Thandi Mokoena');
    expect(account?.textContent).toContain('TM');
    expect(account?.textContent).toContain('Technician');
    expect(el.querySelector('.controller-shell-header .controller-shell-user')).toBeNull();
  });

  it('links to My jobs and titles the page', () => {
    const el = setup().nativeElement as HTMLElement;

    const link = el.querySelector('.controller-shell-nav-item');
    expect(link?.getAttribute('href')).toBe('/jobs');
    expect(el.querySelector('.controller-shell-title')?.textContent).toContain('My jobs');
  });

  it('keeps past jobs, my week, alerts and documents in the rail, with My jobs lit at home', () => {
    unread.set(0);
    const el = setup().nativeElement as HTMLElement;

    const links = el.querySelectorAll('.controller-shell-nav-item');
    expect(links).toHaveLength(5);
    expect(links[3].getAttribute('href')).toBe('/jobs/alerts');
    expect(links[3].querySelector('.controller-shell-nav-item-count')).toBeNull();
    expect(links[4].getAttribute('href')).toBe('/jobs/documents');
    expect(links[4].textContent).toContain('My documents');
    expect(links[2].getAttribute('href')).toBe('/jobs/week');
    expect(links[2].textContent).toContain('My week');
    expect(links[2].classList).not.toContain('controller-shell-nav-item--active');
    expect(links[1].getAttribute('href')).toBe('/jobs/past');
    expect(links[1].textContent).toContain('Past jobs');
    expect(links[0].classList).toContain('controller-shell-nav-item--active');
    expect(links[1].classList).not.toContain('controller-shell-nav-item--active');
  });

  it('says when there is no signal, and when everything saved has been sent', () => {
    const fixture = setup();
    const sync = TestBed.inject(JobSyncService);
    const bar = () =>
      (fixture.nativeElement as HTMLElement).querySelector('.ts-offline')?.textContent?.trim();
    sync.online.set(true);
    fixture.detectChanges();
    expect(bar()).toBeUndefined();

    sync.online.set(false);
    fixture.detectChanges();
    expect(bar()).toContain('No signal.');

    sync.online.set(true);
    sync.allSent.set(true);
    fixture.detectChanges();
    expect(bar()).toBe('All changes sent.');
  });

  it('shows how many alerts are unread', () => {
    unread.set(3);
    const fixture = setup();
    const badge = (fixture.nativeElement as HTMLElement).querySelector(
      'a[href="/jobs/alerts"] .controller-shell-nav-item-count',
    );

    expect(badge?.textContent?.trim()).toBe('3');
    expect(badge?.getAttribute('aria-label')).toBe('3 unread');
  });

  it('signs out through the auth service, once alerts are dealt with', async () => {
    const fixture = setup();

    fixture.componentInstance.logout();
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(logout).toHaveBeenCalled();
  });
});
