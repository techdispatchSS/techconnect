import { provideZonelessChangeDetection, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { TechnicianAlert, TechnicianAlerts } from '../technician.models';
import { Alerts } from './alerts';
import { TechnicianAlertsService } from './technician-alerts.service';

function alert(over: Partial<TechnicianAlert>): TechnicianAlert {
  return {
    id: 'a1',
    type: 'CONTROLLER_NOTE',
    title: 'Note from Corrie',
    body: 'SIM-1001 · Acme: Gate code is 4471.',
    jobId: 'j1',
    documentId: null,
    createdAt: '2026-12-08T09:00:00Z',
    read: false,
    ...over,
  };
}

describe('Alerts', () => {
  let state: ReturnType<typeof signal<TechnicianAlerts | null>>;
  let markRead: ReturnType<typeof vi.fn>;
  let markAllRead: ReturnType<typeof vi.fn>;

  function setup(alerts: TechnicianAlerts | null): ComponentFixture<Alerts> {
    state = signal(alerts);
    markRead = vi.fn();
    markAllRead = vi.fn();
    TestBed.configureTestingModule({
      imports: [Alerts],
      providers: [
        provideZonelessChangeDetection(),
        provideRouter([]),
        {
          provide: TechnicianAlertsService,
          useValue: { state, refresh: vi.fn(), markRead, markAllRead },
        },
      ],
    });
    const fixture = TestBed.createComponent(Alerts);
    fixture.detectChanges();
    return fixture;
  }

  const el = (fixture: ComponentFixture<Alerts>): HTMLElement => fixture.nativeElement;

  it('lists the alerts, newest first, with the unread ones marked', () => {
    const fixture = setup({
      unread: 1,
      alerts: [
        alert({}),
        alert({
          id: 'a2',
          type: 'JOB_CANCELLED',
          title: 'Job cancelled',
          read: true,
        }),
      ],
    });

    const items = el(fixture).querySelectorAll('.ta-item');
    expect(items).toHaveLength(2);
    expect(items[0].classList).toContain('ta-item--unread');
    expect(items[0].getAttribute('aria-label')).toBe('Note from Corrie, unread');
    expect(items[1].classList).toContain('ta-item--warn');
    expect(el(fixture).textContent).toContain('1 unread');
  });

  it('opens the job an alert is about, and marks it read', () => {
    const fixture = setup({ unread: 1, alerts: [alert({})] });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    (el(fixture).querySelector('.ta-item') as HTMLButtonElement).click();

    expect(markRead).toHaveBeenCalledWith('a1');
    expect(navigate).toHaveBeenCalledWith(['/jobs', 'j1']);
  });

  it('opens My documents for an expiry reminder', () => {
    const fixture = setup({
      unread: 0,
      alerts: [alert({ type: 'DOCUMENT_EXPIRING', jobId: null, documentId: 'd1', read: true })],
    });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    (el(fixture).querySelector('.ta-item') as HTMLButtonElement).click();

    expect(markRead).not.toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith(['/jobs', 'documents']);
  });

  it('marks them all read at once', () => {
    const fixture = setup({ unread: 2, alerts: [alert({}), alert({ id: 'a2' })] });

    Array.from(el(fixture).querySelectorAll('button'))
      .find((b) => b.textContent?.includes('Mark all read'))!
      .click();

    expect(markAllRead).toHaveBeenCalled();
  });

  it('says so when there are none', () => {
    const fixture = setup({ unread: 0, alerts: [] });
    expect(el(fixture).textContent).toContain('No alerts yet.');
    expect(el(fixture).textContent).not.toContain('Mark all read');
  });
});
