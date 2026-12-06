import { provideZonelessChangeDetection } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';

import { JobSummary, PageResponse } from '../../controller/controller.models';
import { TechnicianApiService } from '../technician-api.service';
import { PastJobs } from './past-jobs';

function job(overrides: Partial<JobSummary> = {}): JobSummary {
  return {
    id: 'j1',
    incidentId: 'i1',
    ticketRef: 'FD-1042',
    clientName: 'Acme Mining',
    siteAddress: '12 Main Rd, Sandton',
    priority: 'HIGH',
    slaDueAt: null,
    overdue: false,
    technicianId: 't1',
    technicianName: 'Thandi',
    status: 'CLOSED',
    acceptedAt: '2026-12-01T08:00:00Z',
    arrivedAt: null,
    startedAt: null,
    completedAt: null,
    submittedAt: '2026-12-01T12:00:00Z',
    closedAt: '2026-12-02T09:00:00Z',
    photoCount: 4,
    signedOff: true,
    ...overrides,
  };
}

function page(rows: JobSummary[], total: number, number = 0): PageResponse<JobSummary> {
  return { content: rows, page: number, size: 20, totalElements: total, totalPages: 1 };
}

describe('PastJobs', () => {
  let pastJobs: ReturnType<typeof vi.fn>;

  function setup(): ComponentFixture<PastJobs> {
    TestBed.configureTestingModule({
      imports: [PastJobs],
      providers: [
        provideZonelessChangeDetection(),
        provideRouter([]),
        { provide: TechnicianApiService, useValue: { pastJobs } },
      ],
    });
    const fixture = TestBed.createComponent(PastJobs);
    fixture.detectChanges();
    return fixture;
  }

  const el = (fixture: ComponentFixture<PastJobs>) => fixture.nativeElement as HTMLElement;

  it('lists finished jobs as links to each job, with what was sent', () => {
    pastJobs = vi.fn(() =>
      of(
        page(
          [
            job(),
            job({
              id: 'j2',
              clientName: 'Beta Co',
              status: 'SUBMITTED',
              photoCount: 0,
              signedOff: false,
            }),
          ],
          2,
        ),
      ),
    );
    const fixture = setup();

    const cards = el(fixture).querySelectorAll('a.pj-card');
    expect(pastJobs).toHaveBeenCalledWith(0, 20);
    expect(cards).toHaveLength(2);
    expect(cards[0].getAttribute('href')).toBe('/jobs/j1');
    expect(cards[0].textContent).toContain('Closed');
    expect(cards[0].textContent).toContain('4 photos');
    expect(cards[0].textContent).toContain('signed');
    expect(cards[1].textContent).toContain('With the controller');
    expect(cards[1].textContent).toContain('not signed');
    expect(el(fixture).textContent).not.toContain('Show older jobs');
  });

  it('fetches older jobs a page at a time', () => {
    pastJobs = vi.fn(() => of(page([job()], 2)));
    const fixture = setup();
    pastJobs.mockReturnValue(of(page([job({ id: 'j2', clientName: 'Older Co' })], 2, 1)));

    const more = Array.from(el(fixture).querySelectorAll('button')).find((b) =>
      b.textContent?.includes('Show older jobs'),
    )!;
    more.click();
    fixture.detectChanges();

    expect(pastJobs).toHaveBeenLastCalledWith(1, 20);
    expect(el(fixture).querySelectorAll('a.pj-card')).toHaveLength(2);
    expect(el(fixture).textContent).toContain('Older Co');
    expect(el(fixture).textContent).not.toContain('Show older jobs');
  });

  it('says so when there are none, or when they cannot be loaded', () => {
    pastJobs = vi.fn(() => of(page([], 0)));
    expect(el(setup()).textContent).toContain('No finished jobs yet');

    TestBed.resetTestingModule();
    pastJobs = vi.fn(() => throwError(() => new Error('down')));
    expect(el(setup()).textContent).toContain("Couldn't load your past jobs");
  });
});
