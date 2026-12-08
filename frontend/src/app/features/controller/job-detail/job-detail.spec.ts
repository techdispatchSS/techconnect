import { provideZonelessChangeDetection, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { RealtimeEvent, RealtimeService } from '../../../core/realtime/realtime.service';

import { ControllerApiService } from '../controller-api.service';
import { FreshdeskStatus, JobDetail, JobStatus } from '../controller.models';
import { FreshdeskStatusService } from '../freshdesk-status.service';
import { JobCountsService } from '../job-counts.service';
import { JobDetailPage } from './job-detail';

const SIMULATED: FreshdeskStatus = {
  mode: 'SIMULATED',
  simulation: true,
  lastSyncAt: null,
  lastSuccessAt: null,
  lastError: null,
  pushMode: 'DEMO',
};

function detail(status: JobStatus, overrides: Partial<JobDetail> = {}): JobDetail {
  const at = new Date().toISOString();
  const reported = status === 'SUBMITTED' || status === 'CLOSED';
  return {
    job: {
      id: 'j1',
      incidentId: 'i1',
      ticketRef: 'SIM-1001',
      clientName: 'Acme Logistics',
      siteAddress: '1 Main Rd',
      priority: 'HIGH',
      slaDueAt: new Date(Date.now() + 3_600_000).toISOString(),
      overdue: false,
      technicianId: 't1',
      technicianName: 'Thandi Mokoena',
      status,
      acceptedAt: at,
      arrivedAt: null,
      startedAt: null,
      completedAt: null,
      submittedAt: reported ? at : null,
      closedAt: status === 'CLOSED' ? at : null,
      photoCount: 0,
      signedOff: null,
    },
    contactName: 'Pat',
    contactPhone: '011 555 0100',
    siteLatitude: null,
    siteLongitude: null,
    issueType: 'CCTV',
    description: 'Cameras are offline.',
    jobType: 'Incident',
    notesForTechnician: 'Ask for the comms room key.',
    resolutionNotes: reported ? 'Replaced the PoE switch.' : null,
    rootCause: reported ? 'Failed switch' : null,
    recommendations: null,
    labourHours: reported ? 2.5 : null,
    parts: reported
      ? [
          {
            name: '24-port PoE switch',
            quantity: 1,
            serialNumber: 'SN-1',
            partNumber: 'DS-3E1526P',
          },
        ]
      : [],
    closingNotes: status === 'CLOSED' ? 'Verified.' : null,
    closedByName: status === 'CLOSED' ? 'Corrie Controller' : null,
    history: [
      {
        status: 'EN_ROUTE',
        previousStatus: null,
        reason: 'Dispatch accepted',
        changedById: 't1',
        changedByName: 'Thandi Mokoena',
        changedAt: at,
      },
    ],
    canClose: status === 'SUBMITTED',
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
    ...overrides,
  };
}

describe('JobDetailPage', () => {
  const pushes = new Subject<RealtimeEvent>();
  let fixture: ComponentFixture<JobDetailPage>;
  let el: HTMLElement;
  let getJob: ReturnType<typeof vi.fn>;
  let closeJob: ReturnType<typeof vi.fn>;
  let simulateJobStatus: ReturnType<typeof vi.fn>;
  let simulateJobReport: ReturnType<typeof vi.fn>;
  let withdrawJob: ReturnType<typeof vi.fn>;
  let sendTechnicianNote: ReturnType<typeof vi.fn>;

  async function setup(
    first: JobDetail,
    options: { simulation?: boolean; closeFails?: boolean } = {},
  ): Promise<void> {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    getJob = vi.fn(() => of(first));
    closeJob = vi.fn(() =>
      options.closeFails
        ? throwError(
            () =>
              new HttpErrorResponse({
                status: 409,
                error: { error: 'This job is already closed.' },
              }),
          )
        : of(detail('CLOSED')),
    );
    simulateJobStatus = vi.fn((_id: string, status: JobStatus) => of(detail(status)));
    simulateJobReport = vi.fn(() => of(detail('SUBMITTED')));
    withdrawJob = vi.fn(() =>
      of(
        detail('CANCELLED', {
          history: [
            {
              status: 'CANCELLED',
              previousStatus: 'EN_ROUTE',
              reason: 'Needs a fibre specialist',
              changedById: 'c1',
              changedByName: 'Corrie Controller',
              changedAt: new Date().toISOString(),
            },
          ],
        }),
      ),
    );
    sendTechnicianNote = vi.fn(() => of(undefined));

    TestBed.configureTestingModule({
      providers: [
        provideZonelessChangeDetection(),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: RealtimeService, useValue: { on: () => pushes } },
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ jobId: 'j1' }) } },
        },
        {
          provide: ControllerApiService,
          useValue: {
            getJob,
            closeJob,
            simulateJobStatus,
            simulateJobReport,
            withdrawJob,
            sendTechnicianNote,
          },
        },
        {
          provide: FreshdeskStatusService,
          useValue: { status: signal(options.simulation ? SIMULATED : null) },
        },
        { provide: JobCountsService, useValue: { refresh: vi.fn() } },
      ],
    });
    fixture = TestBed.createComponent(JobDetailPage);
    el = fixture.nativeElement;
    await fixture.whenStable();
  }

  afterEach(() => vi.useRealTimers());

  const buttonNamed = (text: string): HTMLButtonElement | undefined =>
    Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) =>
      b.textContent!.includes(text),
    );

  it('shows where the job is, who is on it, and the timeline', async () => {
    await setup(detail('ON_SITE'));

    expect(el.textContent).toContain('SIM-1001');
    expect(el.textContent).toContain('Thandi Mokoena');
    expect(el.textContent).toContain('On site');
    expect(el.textContent).toContain('Dispatch accepted');
    expect(el.textContent).toContain('Ask for the comms room key.');
  });

  it('offers no way to close a job that has not been reported on', async () => {
    await setup(detail('WORK_STARTED'));
    expect(buttonNamed('Close job')).toBeUndefined();
    expect(el.textContent).not.toContain("Technician's report");
  });

  it("shows the customer's sign-off, the photos and the trip", async () => {
    await setup(
      detail('SUBMITTED', {
        resolutionNotes: 'Replaced the switch.',
        signOff: {
          customerName: 'Sipho Dlamini',
          hasSignature: true,
          waivedReason: null,
          signedAt: '2026-12-02T10:30:00Z',
        },
        photos: [
          { id: 'b1', phase: 'BEFORE', uploadedAt: '2026-12-02T08:10:00Z', takenAfterWork: false },
          { id: 'a1', phase: 'AFTER', uploadedAt: '2026-12-02T10:20:00Z', takenAfterWork: false },
        ],
        travel: {
          travelMinutes: 42,
          onSiteMinutes: 135,
          onHoldMinutes: 20,
          distanceKm: 14.3,
          distanceSource: 'ROAD',
          routeDriveMinutes: 21,
        },
      }),
    );
    const http = TestBed.inject(HttpTestingController);

    expect(el.textContent).toContain('Customer sign-off and photos');
    expect(el.textContent).toContain('Sipho Dlamini');
    expect(el.textContent).toContain('Before the work');
    expect(el.textContent).toContain('After the work');
    expect(el.textContent).toContain('42 min');
    expect(el.textContent).toContain('14.3 km by road');
    expect(el.textContent).toContain('Google estimates 21 min for the drive');
    expect(el.textContent).toContain('2 h 15 min');
    expect(el.textContent).toContain('not counting 20 min on hold');
    http.expectOne('/v1/controller/jobs/j1/signature');
    http.expectOne('/v1/controller/jobs/j1/photos/b1');
    http.expectOne('/v1/controller/jobs/j1/photos/a1');

    // Tapping the after photo opens it full size; the arrows step through all three.
    el.querySelectorAll<HTMLButtonElement>('.jd-photo-img')[1].click();
    fixture.detectChanges();
    const viewer = () => el.querySelector('app-photo-viewer')!;
    expect(viewer().textContent).toContain('After the work, photo 1 of 1');
    expect(viewer().textContent).toContain('2 of 3');
    // The full-size picture and its thumbnail in the viewer's strip.
    expect(http.match('/v1/controller/jobs/j1/photos/a1')).toHaveLength(2);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight' }));
    fixture.detectChanges();
    expect(viewer().textContent).toContain('Signed by Sipho Dlamini');

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(el.querySelector('app-photo-viewer')).toBeNull();
  });

  it('says plainly when nobody signed, and why', async () => {
    await setup(
      detail('SUBMITTED', {
        resolutionNotes: 'Replaced the switch.',
        signOff: {
          customerName: null,
          hasSignature: false,
          waivedReason: 'Site manager had left',
          signedAt: '2026-12-02T10:30:00Z',
        },
      }),
    );

    expect(el.textContent).toContain('Not signed by the customer.');
    expect(el.textContent).toContain('Site manager had left');
    TestBed.inject(HttpTestingController).expectNone('/v1/controller/jobs/j1/signature');
  });

  it('shows the report and closes a submitted job with the notes typed', async () => {
    await setup(detail('SUBMITTED'));

    expect(el.textContent).toContain('Replaced the PoE switch.');
    expect(el.textContent).toContain('24-port PoE switch');
    expect(el.textContent).toContain('2.5 hours');

    const notes = el.querySelector<HTMLTextAreaElement>('textarea')!;
    notes.value = '  Verified with the client.  ';
    notes.dispatchEvent(new Event('input'));
    buttonNamed('Close job')!.click();
    await fixture.whenStable();

    expect(closeJob).toHaveBeenCalledWith('j1', 'Verified with the client.');
    expect(el.textContent).toContain('Closed by Corrie Controller');
    expect(buttonNamed('Close job')).toBeUndefined();
  });

  it('shows part numbers, and a visit that needs a return visit leaves the incident open', async () => {
    await setup(
      detail('SUBMITTED', {
        returnVisit: { reason: 'SPECIALIST', notes: 'Needs a fibre splicer.' },
      }),
    );

    expect(el.querySelector('.jd-parts')!.textContent).toContain('DS-3E1526P');
    expect(el.querySelector('.jd-return')!.textContent).toContain(
      'Return visit needed: Needs a specialist.',
    );
    expect(el.querySelector('.jd-return')!.textContent).toContain('Needs a fibre splicer.');
    expect(el.querySelector('.jd-close')!.textContent).toContain(
      'The incident stays open for the return visit',
    );
  });

  it('sends no notes at all when none were typed', async () => {
    await setup(detail('SUBMITTED'));
    buttonNamed('Close job')!.click();
    await fixture.whenStable();
    expect(closeJob).toHaveBeenCalledWith('j1', null);
  });

  it('says why a close was refused, and keeps the job as it is', async () => {
    await setup(detail('SUBMITTED'), { closeFails: true });
    buttonNamed('Close job')!.click();
    await fixture.whenStable();

    expect(el.textContent).toContain('This job is already closed.');
  });

  it('keeps re-reading a job in hand, and stops once it is closed', async () => {
    await setup(detail('ON_SITE'));
    expect(getJob).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(10_000);
    await fixture.whenStable();
    expect(getJob).toHaveBeenCalledTimes(2);

    getJob.mockClear();
    TestBed.resetTestingModule();
    await setup(detail('CLOSED'));
    getJob.mockClear();
    vi.advanceTimersByTime(60_000);
    await fixture.whenStable();
    expect(getJob).not.toHaveBeenCalled();
  });

  describe('demo controls', () => {
    it('are only there when simulation is on', async () => {
      await setup(detail('ON_SITE'));
      expect(el.querySelector('.jd-sim')).toBeNull();
    });

    it('take the technician to their next step', async () => {
      await setup(detail('EN_ROUTE'), { simulation: true });

      buttonNamed('Arrive on site')!.click();
      await fixture.whenStable();

      expect(simulateJobStatus).toHaveBeenCalledWith('j1', 'ON_SITE', null);
      expect(el.textContent).toContain('On site');
    });

    it('submit the report once the work is complete', async () => {
      await setup(detail('COMPLETE'), { simulation: true });

      buttonNamed('Submit report')!.click();
      await fixture.whenStable();

      expect(simulateJobReport).toHaveBeenCalledWith('j1');
      expect(el.textContent).toContain('Replaced the PoE switch.');
    });

    it('put a job on hold with a reason the controller will see', async () => {
      await setup(detail('WORK_STARTED'), { simulation: true });

      const reason = el.querySelector<HTMLInputElement>('.jd-sim-reason')!;
      reason.value = 'Client has not opened the comms room';
      reason.dispatchEvent(new Event('input'));
      buttonNamed('Put on hold')!.click();
      await fixture.whenStable();

      expect(simulateJobStatus).toHaveBeenCalledWith(
        'j1',
        'ON_HOLD',
        'Client has not opened the comms room',
      );
    });

    it('go away once the report is in: the controller takes over', async () => {
      await setup(detail('SUBMITTED'), { simulation: true });
      expect(el.querySelector('.jd-sim')).toBeNull();
    });
  });

  describe('while the technician is on the job (#93)', () => {
    function type(selector: string, value: string): void {
      const field = el.querySelector<HTMLInputElement | HTMLTextAreaElement>(selector)!;
      field.value = value;
      field.dispatchEvent(new Event('input'));
    }

    it('sends the technician a note, and clears it once sent', async () => {
      await setup(detail('EN_ROUTE'));

      buttonNamed('Send note')!.click();
      fixture.detectChanges();
      expect(sendTechnicianNote).not.toHaveBeenCalled();
      expect(el.textContent).toContain('Write the note first.');

      type('#jd-note', '  Gate code is 4471. ');
      buttonNamed('Send note')!.click();
      fixture.detectChanges();

      expect(sendTechnicianNote).toHaveBeenCalledWith('j1', 'Gate code is 4471.');
      expect(el.textContent).toContain('Sent.');
      expect(el.querySelector<HTMLTextAreaElement>('#jd-note')!.value).toBe('');
    });

    it('takes the job off the technician to send it to someone else', async () => {
      await setup(detail('ON_SITE'));
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      buttonNamed('Send to someone else')!.click();
      fixture.detectChanges();
      expect(withdrawJob).not.toHaveBeenCalled();
      expect(el.textContent).toContain('Say why the job is being taken off the technician.');

      type('#jd-withdraw-reason', 'Needs a fibre specialist');
      buttonNamed('Send to someone else')!.click();
      fixture.detectChanges();

      expect(withdrawJob).toHaveBeenCalledWith('j1', 'Needs a fibre specialist', true);
      expect(navigate).toHaveBeenCalledWith(['/incidents', 'dispatch', 'i1']);
      expect(el.textContent!.replace(/\s+/g, ' ')).toContain(
        'Thandi Mokoena was taken off this job: Needs a fibre specialist',
      );
    });

    it('can send the job back to the queue instead', async () => {
      await setup(detail('WORK_STARTED'));
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');

      type('#jd-withdraw-reason', 'Client cancelled');
      buttonNamed('Back to the queue')!.click();
      fixture.detectChanges();

      expect(withdrawJob).toHaveBeenCalledWith('j1', 'Client cancelled', false);
      expect(navigate).not.toHaveBeenCalled();
    });

    it('offers neither once the report is in', async () => {
      await setup(detail('SUBMITTED'));
      expect(buttonNamed('Send note')).toBeUndefined();
      expect(buttonNamed('Back to the queue')).toBeUndefined();
    });
  });
});
