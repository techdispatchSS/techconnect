import { HttpErrorResponse } from '@angular/common/http';
import { provideZonelessChangeDetection } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { JobStatus } from '../../controller/controller.models';
import { TechnicianApiService } from '../technician-api.service';
import { MyJob } from '../technician.models';
import { JobSyncService } from './job-sync.service';
import { MemoryOutboxStore, OUTBOX_STORE } from './outbox-store';

function myJob(status: JobStatus, id = 'j1'): MyJob {
  return {
    detail: {
      job: { id, technicianId: 't1', technicianName: 'Thandi', status, submittedAt: null },
      history: [],
      photos: [],
      parts: [],
    },
    nextSteps: [],
    contacts: [],
    site: {
      accessNotes: null,
      infrastructureType: null,
      inventoryNotes: null,
      additionalNotes: null,
      dispatchSiteContact: null,
      hasTicketFiles: false,
      previousVisits: [],
    },
  } as unknown as MyJob;
}

const noSignal = () => throwError(() => new HttpErrorResponse({ status: 0 }));

describe('JobSyncService', () => {
  let api: {
    updateJobStatus: ReturnType<typeof vi.fn>;
    addPhoto: ReturnType<typeof vi.fn>;
    submitReport: ReturnType<typeof vi.fn>;
    lastSeen: ReturnType<typeof vi.fn>;
  };
  let store: MemoryOutboxStore;
  let sync: JobSyncService;

  beforeEach(() => {
    api = {
      updateJobStatus: vi.fn(),
      addPhoto: vi.fn(),
      submitReport: vi.fn(),
      lastSeen: vi.fn().mockReturnValue(myJob('EN_ROUTE')),
    };
    store = new MemoryOutboxStore();
    TestBed.configureTestingModule({
      providers: [
        provideZonelessChangeDetection(),
        { provide: TechnicianApiService, useValue: api },
        { provide: OUTBOX_STORE, useValue: store },
      ],
    });
    sync = TestBed.inject(JobSyncService);
  });

  it('sends straight to the server when it can', async () => {
    api.updateJobStatus.mockReturnValue(of(myJob('ON_SITE')));

    const result = await sync.step('j1', 'ON_SITE', null, null);

    expect(result.saved).toBe(false);
    expect(result.job.detail.job.status).toBe('ON_SITE');
    expect(api.updateJobStatus).toHaveBeenCalledWith('j1', 'ON_SITE', undefined, null, {
      key: expect.any(String),
      occurredAt: expect.any(String),
    });
    expect(sync.pendingCount()).toBe(0);
  });

  it('saves the step on the phone when there is no signal, and shows the job moved on', async () => {
    api.updateJobStatus.mockReturnValue(noSignal());

    const result = await sync.step('j1', 'ON_SITE', null, null);

    expect(result.saved).toBe(true);
    expect(result.job.detail.job.status).toBe('ON_SITE');
    expect(result.job.nextSteps).toEqual(['WORK_STARTED']);
    expect(sync.pendingFor('j1')).toBe(1);
    expect(sync.online()).toBe(false);
    expect(await store.all()).toHaveLength(1);
  });

  it('says there is no connection when the phone has never had the job', async () => {
    api.lastSeen.mockReturnValue(null);
    api.updateJobStatus.mockReturnValue(noSignal());

    await expect(sync.step('j1', 'ON_SITE', null, null)).rejects.toMatchObject({ status: 0 });
    expect(sync.pendingCount()).toBe(0);
  });

  it('queues behind what is already waiting for the job, without trying the server first', async () => {
    api.updateJobStatus.mockReturnValue(noSignal());
    await sync.step('j1', 'ON_SITE', null, null);
    api.updateJobStatus.mockClear();

    const result = await sync.step('j1', 'WORK_STARTED', null, null);

    expect(api.updateJobStatus).not.toHaveBeenCalled();
    expect(result.job.detail.job.status).toBe('WORK_STARTED');
    expect(sync.pendingFor('j1')).toBe(2);
  });

  it('sends what was saved in order, with the same keys, and says when the job is caught up', async () => {
    api.updateJobStatus.mockReturnValue(noSignal());
    await sync.step('j1', 'ON_SITE', null, null);
    await sync.step('j1', 'WORK_STARTED', null, null);
    const keys = sync.pending().map((item) => item.key);
    const sent: string[] = [];
    sync.sent.subscribe((jobId) => sent.push(jobId));
    api.updateJobStatus.mockReset();
    api.updateJobStatus.mockReturnValue(of(myJob('WORK_STARTED')));

    await sync.flush();

    expect(api.updateJobStatus.mock.calls.map((call) => [call[1], call[4].key])).toEqual([
      ['ON_SITE', keys[0]],
      ['WORK_STARTED', keys[1]],
    ]);
    expect(sync.pendingCount()).toBe(0);
    expect(sync.online()).toBe(true);
    expect(sent).toEqual(['j1']);
    expect(await store.all()).toHaveLength(0);
  });

  it('keeps everything to try again when the server is down', async () => {
    api.updateJobStatus.mockReturnValue(noSignal());
    await sync.step('j1', 'ON_SITE', null, null);
    api.updateJobStatus.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));

    await sync.flush();

    expect(sync.pendingFor('j1')).toBe(1);
    expect(sync.problems()).toEqual({});
  });

  it("drops a job's saved changes the server turns down, and says why", async () => {
    api.updateJobStatus.mockReturnValue(noSignal());
    await sync.step('j1', 'ON_SITE', null, null);
    await sync.step('j1', 'WORK_STARTED', null, null);
    api.updateJobStatus.mockReturnValue(
      throwError(
        () => new HttpErrorResponse({ status: 409, error: { error: 'The job was closed.' } }),
      ),
    );

    await sync.flush();

    expect(sync.pendingCount()).toBe(0);
    expect(sync.problems()['j1']).toBe(
      "2 changes saved on this phone couldn't be sent: The job was closed.",
    );
    sync.dismissProblem('j1');
    expect(sync.problems()).toEqual({});
  });

  it('passes on any other failure for the screen to show', async () => {
    api.updateJobStatus.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));

    await expect(sync.step('j1', 'ON_SITE', null, null)).rejects.toMatchObject({ status: 409 });
    expect(sync.pendingCount()).toBe(0);
  });

  it.each([502, 503, 504])('saves the step when the server is down (%i)', async (status) => {
    api.updateJobStatus.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));

    const result = await sync.step('j1', 'ON_SITE', null, null);

    expect(result.saved).toBe(true);
    expect(sync.pendingFor('j1')).toBe(1);
    expect(sync.serverAway()).toBe(true);
    expect(sync.online()).toBe(true);
  });

  it("leaves the server's own errors for the screen to show", async () => {
    api.updateJobStatus.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

    await expect(sync.step('j1', 'ON_SITE', null, null)).rejects.toMatchObject({ status: 500 });
    expect(sync.pendingCount()).toBe(0);
  });

  it('says for a moment that everything was sent', async () => {
    api.updateJobStatus.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    await sync.step('j1', 'ON_SITE', null, null);
    expect(sync.allSent()).toBe(false);
    api.updateJobStatus.mockReturnValue(of(myJob('ON_SITE')));

    vi.useFakeTimers();
    try {
      await sync.flush();
      expect(sync.allSent()).toBe(true);
      expect(sync.serverAway()).toBe(false);

      vi.advanceTimersByTime(JobSyncService.ALL_SENT_MS);
      expect(sync.allSent()).toBe(false);
    } finally {
      vi.useRealTimers();
    }
  });

  it("doesn't say everything was sent when some of it was turned down", async () => {
    api.updateJobStatus.mockReturnValue(noSignal());
    await sync.step('j1', 'ON_SITE', null, null);
    await sync.step('j1', 'WORK_STARTED', null, null);
    api.updateJobStatus
      .mockReturnValueOnce(of(myJob('ON_SITE')))
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409 })));

    await sync.flush();

    expect(sync.pendingCount()).toBe(0);
    expect(sync.allSent()).toBe(false);
  });

  it('forgets everything on sign-out', async () => {
    api.updateJobStatus.mockReturnValue(noSignal());
    await sync.step('j1', 'ON_SITE', null, null);

    await sync.clear();

    expect(sync.pendingCount()).toBe(0);
    expect(await store.all()).toHaveLength(0);
  });
});
