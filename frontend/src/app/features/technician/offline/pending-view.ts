import { JobStatus, JobSummary } from '../../controller/controller.models';
import { MyJob } from '../technician.models';
import { OutboxItem } from './outbox-store';

/**
 * Where a technician can take a job from each status: the server's rules, mirrored so the app can
 * keep going while offline (#88). The server still decides when the steps arrive.
 */
export const NEXT_STEPS: Readonly<Partial<Record<JobStatus, readonly JobStatus[]>>> = {
  EN_ROUTE: ['ON_SITE'],
  ON_SITE: ['WORK_STARTED'],
  WORK_STARTED: ['ON_HOLD', 'COMPLETE'],
  ON_HOLD: ['WORK_RESUMED'],
  WORK_RESUMED: ['ON_HOLD', 'COMPLETE'],
  COMPLETE: [],
};

/**
 * The job as it will be once what is saved on the phone has been sent: the last step taken, the
 * photos waiting (shown from the phone), and a report sent in. `photoUrl` gives a local address
 * for a saved photo.
 */
export function withPending(
  job: MyJob,
  items: readonly OutboxItem[],
  photoUrl: (key: string, photo: Blob) => string,
): MyJob {
  const mine = items.filter((item) => item.jobId === job.detail.job.id);
  if (mine.length === 0) {
    return job;
  }
  let detail = job.detail;
  let nextSteps = job.nextSteps;
  for (const item of mine) {
    switch (item.kind) {
      case 'status':
        detail = {
          ...detail,
          job: { ...detail.job, status: item.status },
          history: [
            ...detail.history,
            {
              status: item.status,
              previousStatus: detail.job.status,
              reason: item.reason,
              changedById: detail.job.technicianId,
              changedByName: detail.job.technicianName,
              changedAt: item.createdAt,
            },
          ],
        };
        nextSteps = NEXT_STEPS[item.status] ?? [];
        break;
      case 'photo':
        detail = {
          ...detail,
          photos: [
            ...detail.photos,
            {
              id: `pending-${item.key}`,
              phase: item.phase,
              uploadedAt: item.createdAt,
              takenAfterWork: false,
              localUrl: photoUrl(item.key, item.photo),
            },
          ],
        };
        break;
      case 'report':
        detail = {
          ...detail,
          job: { ...detail.job, status: 'SUBMITTED', submittedAt: item.createdAt },
          resolutionNotes: item.report.resolutionNotes,
          rootCause: item.report.rootCause,
          recommendations: item.report.recommendations,
          labourHours: item.report.labourHours,
          parts: item.report.parts.map((part) => ({ ...part })),
          returnVisit: item.report.returnVisit ?? null,
          signOff: {
            customerName: item.report.signOff.customerName,
            // The signature is on the phone, not the server, until the report is sent.
            hasSignature: false,
            waivedReason: item.report.signOff.customerUnavailableReason,
            signedAt: item.createdAt,
          },
        };
        nextSteps = [];
        break;
    }
  }
  return { ...job, detail, nextSteps };
}

/** A job in the list, at the status it will have once the phone's saved steps are sent. */
export function summaryWithPending(job: JobSummary, items: readonly OutboxItem[]): JobSummary {
  let status = job.status;
  for (const item of items) {
    if (item.jobId !== job.id) {
      continue;
    }
    if (item.kind === 'status') {
      status = item.status;
    } else if (item.kind === 'report') {
      status = 'SUBMITTED';
    }
  }
  return status === job.status ? job : { ...job, status };
}
