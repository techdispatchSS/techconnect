import { HttpErrorResponse } from '@angular/common/http';
import { provideZonelessChangeDetection } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, Subject, of, throwError } from 'rxjs';
import { RealtimeEvent, RealtimeService } from '../../../core/realtime/realtime.service';

import { JobDetail, JobStatus } from '../../controller/controller.models';
import { DeviceLocationService } from '../device-location.service';
import { TechnicianApiService } from '../technician-api.service';
import { MyJob } from '../technician.models';
import { TechnicianJob } from './technician-job';

function myJob(status: JobStatus, nextSteps: JobStatus[]): MyJob {
  const detail: JobDetail = {
    job: {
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
      status,
      acceptedAt: '2026-10-25T08:00:00Z',
      arrivedAt: null,
      startedAt: null,
      completedAt: null,
      submittedAt: null,
      closedAt: null,
      photoCount: 0,
      signedOff: null,
    },
    contactName: 'Sipho',
    contactPhone: '+27 82 000 0000',
    siteLatitude: -26.1076,
    siteLongitude: 28.0567,
    issueType: 'CCTV',
    description: 'Cameras on the east fence are down.',
    jobType: null,
    notesForTechnician: 'Ask for the gate code at reception.',
    resolutionNotes: null,
    rootCause: null,
    recommendations: null,
    labourHours: null,
    parts: [],
    closingNotes: null,
    closedByName: null,
    history: [
      {
        status: 'EN_ROUTE',
        previousStatus: null,
        reason: 'Dispatch accepted',
        changedById: 't1',
        changedByName: 'Thandi',
        changedAt: '2026-10-25T08:00:00Z',
      },
    ],
    canClose: false,
    photos: [],
    signOff: null,
    travel: {
      travelMinutes: null,
      onSiteMinutes: null,
      onHoldMinutes: 0,
      distanceKm: null,
      distanceSource: null,
      routeDriveMinutes: null,
    },
    returnVisit: null,
  };
  return {
    detail,
    nextSteps,
    contacts: [
      { role: 'SITE', name: 'Sipho', phone: '+27 82 000 0000', whatsapp: '27820000000' },
      { role: 'CONTROLLER', name: 'Lerato', phone: '011 555 0100', whatsapp: '27115550100' },
    ],
    site: {
      accessNotes: null,
      infrastructureType: null,
      inventoryNotes: null,
      additionalNotes: null,
      dispatchSiteContact: null,
      hasTicketFiles: false,
      previousVisits: [],
    },
  };
}

/** Every step goes with a key and the time it was taken, so a retry is only done once. */
const sent = { key: expect.any(String), occurredAt: expect.any(String) };

describe('TechnicianJob', () => {
  const pushes = new Subject<RealtimeEvent>();
  let api: {
    myJob: ReturnType<typeof vi.fn>;
    updateJobStatus: ReturnType<typeof vi.fn>;
    lastSeen?: ReturnType<typeof vi.fn>;
    ticketFiles?: ReturnType<typeof vi.fn>;
  };
  let location: { current: ReturnType<typeof vi.fn> };

  /** Lets the position lookup on arrival settle. */
  async function settle(fixture: ComponentFixture<TechnicianJob>): Promise<void> {
    await new Promise((resolve) => setTimeout(resolve, 0));
    fixture.detectChanges();
  }

  function setup(start: Observable<MyJob>): ComponentFixture<TechnicianJob> {
    api.myJob.mockReturnValue(start);
    TestBed.configureTestingModule({
      imports: [TechnicianJob],
      providers: [
        provideZonelessChangeDetection(),
        { provide: RealtimeService, useValue: { on: () => pushes } },
        provideRouter([]),
        { provide: TechnicianApiService, useValue: api },
        { provide: DeviceLocationService, useValue: location },
      ],
    });
    const fixture = TestBed.createComponent(TechnicianJob);
    fixture.componentRef.setInput('id', 'j1');
    fixture.detectChanges();
    return fixture;
  }

  function el(fixture: ComponentFixture<TechnicianJob>): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function buttons(fixture: ComponentFixture<TechnicianJob>): string[] {
    return [...el(fixture).querySelectorAll('.tj-actions button')].map(
      (b) => b.textContent?.trim() ?? '',
    );
  }

  function click(fixture: ComponentFixture<TechnicianJob>, label: string): void {
    const button = [...el(fixture).querySelectorAll('button')].find(
      (b) => b.textContent?.trim() === label,
    );
    button!.click();
    fixture.detectChanges();
  }

  beforeEach(() => {
    api = { myJob: vi.fn(), updateJobStatus: vi.fn() };
    location = { current: vi.fn().mockResolvedValue({ latitude: -26.1077, longitude: 28.0568 }) };
  });

  it('shows who to see, how to get there, and the history', () => {
    const fixture = setup(of(myJob('EN_ROUTE', ['ON_SITE'])));
    const text = el(fixture).textContent ?? '';

    expect(api.myJob).toHaveBeenCalledWith('j1');
    expect(text).toContain('Acme Mining');
    expect(text).toContain('Sipho');
    expect(el(fixture).querySelector('a[href="tel:+27820000000"]')).not.toBeNull();
    expect(el(fixture).querySelector('a[href="https://wa.me/27820000000"]')).not.toBeNull();
    expect(el(fixture).querySelector('a[href="tel:0115550100"]')).not.toBeNull();
    expect(text).toContain('Lerato');
    const navigate = el(fixture).querySelector<HTMLAnchorElement>('a.tj-navigate');
    expect(navigate?.getAttribute('href')).toContain('destination=-26.1076%2C28.0567');
    expect(navigate?.getAttribute('target')).toBe('_blank');
    expect(text).toContain('Ask for the gate code at reception.');
    expect(text).toContain('Dispatch accepted');
  });

  it('re-reads only when this job is the one that moved', () => {
    const fixture = setup(of(myJob('EN_ROUTE', ['ON_SITE'])));
    expect(api.myJob).toHaveBeenCalledTimes(1);

    pushes.next({
      type: 'JOB_CHANGED',
      incidentId: 'i1',
      dispatchId: 'd1',
      jobId: 'another',
      status: 'ON_SITE',
    });
    expect(api.myJob).toHaveBeenCalledTimes(1);

    pushes.next({
      type: 'JOB_CHANGED',
      incidentId: 'i1',
      dispatchId: 'd1',
      jobId: 'j1',
      status: 'ON_SITE',
    });
    fixture.detectChanges();
    expect(api.myJob).toHaveBeenCalledTimes(2);
  });

  it('moves the job on with one tap, saying where they arrived, and shows the next steps', async () => {
    const fixture = setup(of(myJob('EN_ROUTE', ['ON_SITE'])));
    expect(buttons(fixture)).toEqual(["I've arrived"]);
    api.updateJobStatus.mockReturnValue(of(myJob('ON_SITE', ['WORK_STARTED'])));

    click(fixture, "I've arrived");
    await settle(fixture);

    expect(api.updateJobStatus).toHaveBeenCalledWith(
      'j1',
      'ON_SITE',
      undefined,
      { latitude: -26.1077, longitude: 28.0568 },
      sent,
    );
    expect(buttons(fixture)).toEqual(['Start work']);
  });

  it('still arrives when the phone will not say where it is', async () => {
    location.current.mockRejectedValue(new Error('denied'));
    const fixture = setup(of(myJob('EN_ROUTE', ['ON_SITE'])));
    api.updateJobStatus.mockReturnValue(of(myJob('ON_SITE', ['WORK_STARTED'])));

    click(fixture, "I've arrived");
    await settle(fixture);

    expect(api.updateJobStatus).toHaveBeenCalledWith('j1', 'ON_SITE', undefined, null, sent);
  });

  it('shows the photos panel from arriving on site', () => {
    expect(
      (setup(of(myJob('EN_ROUTE', ['ON_SITE']))).nativeElement as HTMLElement).querySelector(
        'app-job-photos',
      ),
    ).toBeNull();
    TestBed.resetTestingModule();
    const onSite = setup(of(myJob('ON_SITE', ['WORK_STARTED'])));
    expect(el(onSite).querySelector('app-job-photos')).not.toBeNull();
  });

  it('makes navigating the main thing while en route, and arriving the next', () => {
    const fixture = setup(of(myJob('EN_ROUTE', ['ON_SITE'])));
    const navigate = el(fixture).querySelector('a.tj-navigate')!;
    const arrived = el(fixture).querySelector('.tj-actions button')!;

    expect(navigate.classList).toContain('controller-btn-primary');
    expect(arrived.classList).toContain('controller-btn-secondary');
  });

  it('keeps navigation to hand on site, and drops it once the work is done', () => {
    const onSite = setup(of(myJob('ON_SITE', ['WORK_STARTED'])));
    expect(el(onSite).querySelector('a.tj-navigate')?.classList).toContain(
      'controller-btn-secondary',
    );
    expect(el(onSite).querySelector('.tj-actions button')?.classList).toContain(
      'controller-btn-primary',
    );

    TestBed.resetTestingModule();
    api = { myJob: vi.fn(), updateJobStatus: vi.fn() };
    expect(el(setup(of(myJob('COMPLETE', [])))).querySelector('a.tj-navigate')).toBeNull();
  });

  it('offers completing before going on hold', () => {
    const fixture = setup(of(myJob('WORK_STARTED', ['ON_HOLD', 'COMPLETE'])));

    expect(buttons(fixture)).toEqual(['Mark work complete', 'Put on hold']);
  });

  it('asks why before putting the job on hold', async () => {
    const fixture = setup(of(myJob('WORK_STARTED', ['ON_HOLD', 'COMPLETE'])));
    api.updateJobStatus.mockReturnValue(of(myJob('ON_HOLD', ['WORK_RESUMED'])));

    click(fixture, 'Put on hold');
    click(fixture, 'Put on hold');
    expect(api.updateJobStatus).not.toHaveBeenCalled();
    expect(el(fixture).textContent).toContain('Say why the job is being put on hold.');

    const reason = el(fixture).querySelector('textarea') as HTMLTextAreaElement;
    reason.value = 'Waiting for parts';
    reason.dispatchEvent(new Event('input'));
    click(fixture, 'Put on hold');
    await settle(fixture);

    expect(api.updateJobStatus).toHaveBeenCalledWith(
      'j1',
      'ON_HOLD',
      'Waiting for parts',
      null,
      sent,
    );
    expect(buttons(fixture)).toEqual(['Resume work']);
  });

  it('opens the report once the work is complete, and shows it read-only once submitted', () => {
    const fixture = setup(of(myJob('COMPLETE', [])));
    expect(el(fixture).querySelector('app-job-report-form')).not.toBeNull();
    const submitted = myJob('SUBMITTED', []);
    fixture.componentInstance.job.set({
      ...submitted,
      detail: {
        ...submitted.detail,
        resolutionNotes: 'Replaced the PoE switch.',
        rootCause: 'Failed switch.',
        labourHours: 2.5,
        parts: [{ name: 'PoE switch', quantity: 1, serialNumber: 'SN-1', partNumber: 'PN-9' }],
      },
    });
    fixture.detectChanges();

    expect(el(fixture).querySelector('app-job-report-form')).toBeNull();
    const text = el(fixture).textContent ?? '';
    expect(text).toContain('The controller will review it');
    expect(text).toContain('Replaced the PoE switch.');
    expect(text).toContain('1 × PoE switch');
    expect(text).toContain('Part no. PN-9');
    expect(text).toContain('Serial SN-1');
    expect(text).not.toContain('Return visit needed');

    fixture.componentInstance.job.set({
      ...submitted,
      detail: {
        ...submitted.detail,
        resolutionNotes: 'Found the burnt-out motor.',
        returnVisit: { reason: 'PARTS', notes: 'Motor ordered.' },
      },
    });
    fixture.detectChanges();
    const later = el(fixture).textContent ?? '';
    expect(later).toContain('Return visit needed');
    expect(later).toContain('Waiting for parts: Motor ordered.');
    expect(later).toContain('and arrange the return visit');
  });

  it('asks once more before marking the work complete', async () => {
    const fixture = setup(of(myJob('WORK_RESUMED', ['ON_HOLD', 'COMPLETE'])));
    api.updateJobStatus.mockReturnValue(of(myJob('COMPLETE', [])));

    click(fixture, 'Mark work complete');
    expect(api.updateJobStatus).not.toHaveBeenCalled();
    expect(el(fixture).textContent).toContain("You can't undo this.");

    click(fixture, 'Mark work complete');
    await settle(fixture);

    expect(api.updateJobStatus).toHaveBeenCalledWith('j1', 'COMPLETE', undefined, null, sent);
    expect(el(fixture).querySelector('app-job-report-form')).not.toBeNull();
  });

  it('shows where the job really is when the server refuses a step', async () => {
    const fixture = setup(of(myJob('EN_ROUTE', ['ON_SITE'])));
    api.updateJobStatus.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { error: 'A job that is on site cannot move to on site.' },
          }),
      ),
    );
    api.myJob.mockReturnValue(of(myJob('ON_SITE', ['WORK_STARTED'])));

    click(fixture, "I've arrived");
    await settle(fixture);

    expect(el(fixture).textContent).toContain('A job that is on site cannot move to on site.');
    expect(buttons(fixture)).toContain('Start work');
  });

  it('tells them how to get in, what is there, and what was done on earlier visits', () => {
    const job = myJob('EN_ROUTE', ['ON_SITE']);
    const fixture = setup(
      of({
        ...job,
        site: {
          ...job.site,
          accessNotes: 'Gate code 4412; sign in at security.',
          inventoryNotes: '8 cameras, 1 NVR in the server room.',
          previousVisits: [
            {
              visitedAt: '2026-09-01T10:00:00Z',
              technicianName: 'Bongani',
              byYou: false,
              status: 'CLOSED',
              resolutionNotes: 'Re-terminated the east fence cable.',
              rootCause: null,
              recommendations: null,
            },
          ],
        },
      }),
    );
    const text = el(fixture).textContent ?? '';

    expect(text).toContain('About the site');
    expect(text).toContain('Gate code 4412; sign in at security.');
    expect(text).toContain('8 cameras, 1 NVR in the server room.');
    expect(text).toContain('Earlier visits here');
    expect(text).toContain('Bongani');
    expect(text).toContain('Re-terminated the east fence cable.');
  });

  it("lists the ticket's files only when asked", () => {
    const job = myJob('EN_ROUTE', ['ON_SITE']);
    api.ticketFiles = vi.fn().mockReturnValue(
      of([
        {
          name: 'floor-plan.pdf',
          contentType: 'application/pdf',
          size: 2048,
          url: 'https://x/f',
        },
      ]),
    );
    const fixture = setup(of({ ...job, site: { ...job.site, hasTicketFiles: true } }));
    expect(api.ticketFiles).not.toHaveBeenCalled();

    click(fixture, "Show the ticket's files");

    expect(api.ticketFiles).toHaveBeenCalledWith('j1');
    expect(el(fixture).querySelector('a[href="https://x/f"]')?.textContent).toContain(
      'floor-plan.pdf',
    );
  });

  it('keeps going without signal, saving the step on the phone', async () => {
    const start = myJob('EN_ROUTE', ['ON_SITE']);
    api.lastSeen = vi.fn().mockReturnValue(start);
    const fixture = setup(of(start));
    api.updateJobStatus.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 0, statusText: 'Unknown Error' })),
    );

    click(fixture, "I've arrived");
    await settle(fixture);
    await settle(fixture);

    expect(el(fixture).textContent).toContain('Saved on this phone.');
    expect(buttons(fixture)).toEqual(['Start work']);
  });

  it("says when the job isn't theirs", () => {
    const fixture = setup(throwError(() => new HttpErrorResponse({ status: 404 })));

    expect(el(fixture).textContent).toContain('Job not found');
  });
});
