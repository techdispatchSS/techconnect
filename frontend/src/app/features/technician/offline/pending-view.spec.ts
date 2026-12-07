import { JobSummary } from '../../controller/controller.models';
import { MyJob } from '../technician.models';
import { OutboxItem } from './outbox-store';
import { summaryWithPending, withPending } from './pending-view';

function job(): MyJob {
  return {
    detail: {
      job: {
        id: 'j1',
        technicianId: 't1',
        technicianName: 'Thandi',
        status: 'ON_SITE',
        submittedAt: null,
      },
      history: [],
      photos: [],
      parts: [],
    },
    nextSteps: ['WORK_STARTED'],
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

const url = () => 'blob:photo';

describe('withPending', () => {
  it('leaves a job with nothing waiting as it is', () => {
    const start = job();
    const other: OutboxItem = {
      kind: 'status',
      key: 'k0',
      jobId: 'another',
      createdAt: '2026-12-07T08:00:00Z',
      status: 'WORK_STARTED',
      reason: null,
      at: null,
    };

    expect(withPending(start, [other], url)).toBe(start);
  });

  it('applies saved steps and photos in order, with the steps that follow', () => {
    const items: OutboxItem[] = [
      {
        kind: 'status',
        key: 'k1',
        jobId: 'j1',
        createdAt: '2026-12-07T08:00:00Z',
        status: 'WORK_STARTED',
        reason: null,
        at: null,
      },
      {
        kind: 'photo',
        key: 'k2',
        jobId: 'j1',
        createdAt: '2026-12-07T08:05:00Z',
        phase: 'BEFORE',
        photo: new Blob(['x']),
      },
      {
        kind: 'status',
        key: 'k3',
        jobId: 'j1',
        createdAt: '2026-12-07T08:10:00Z',
        status: 'ON_HOLD',
        reason: 'Waiting for parts',
        at: null,
      },
    ];

    const view = withPending(job(), items, url);

    expect(view.detail.job.status).toBe('ON_HOLD');
    expect(view.nextSteps).toEqual(['WORK_RESUMED']);
    expect(view.detail.history.map((h) => [h.previousStatus, h.status, h.reason])).toEqual([
      ['ON_SITE', 'WORK_STARTED', null],
      ['WORK_STARTED', 'ON_HOLD', 'Waiting for parts'],
    ]);
    expect(view.detail.photos).toEqual([
      expect.objectContaining({ id: 'pending-k2', phase: 'BEFORE', localUrl: 'blob:photo' }),
    ]);
  });

  it('shows a saved report as sent in, without a signature yet', () => {
    const view = withPending(
      job(),
      [
        {
          kind: 'report',
          key: 'k4',
          jobId: 'j1',
          createdAt: '2026-12-07T09:00:00Z',
          report: {
            resolutionNotes: 'Replaced the switch.',
            rootCause: 'Failed switch.',
            recommendations: null,
            labourHours: 2,
            parts: [],
            signOff: { customerName: 'Sipho', customerUnavailableReason: null },
          },
        } as unknown as OutboxItem,
      ],
      url,
    );

    expect(view.detail.job.status).toBe('SUBMITTED');
    expect(view.nextSteps).toEqual([]);
    expect(view.detail.resolutionNotes).toBe('Replaced the switch.');
    expect(view.detail.signOff).toEqual(
      expect.objectContaining({ customerName: 'Sipho', hasSignature: false }),
    );
  });
});

describe('summaryWithPending', () => {
  const summary = { id: 'j1', status: 'EN_ROUTE' } as JobSummary;

  it('shows the status the job will have once its steps are sent', () => {
    const items: OutboxItem[] = [
      {
        kind: 'status',
        key: 'k1',
        jobId: 'j1',
        createdAt: '2026-12-07T08:00:00Z',
        status: 'ON_SITE',
        reason: null,
        at: null,
      },
    ];

    expect(summaryWithPending(summary, items).status).toBe('ON_SITE');
  });

  it('leaves it alone when nothing for it is waiting', () => {
    expect(summaryWithPending(summary, [])).toBe(summary);
  });
});
