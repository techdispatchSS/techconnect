import { ViewerPhoto } from '../../shared/photo-viewer/photo-viewer';
import { JobDetail, PhotoPhase } from './controller.models';

/** The order photos are shown in: before, after, then replaced parts' serial plates (#89). */
export const PHASE_ORDER: Readonly<Record<PhotoPhase, number>> = { BEFORE: 0, AFTER: 1, PART: 2 };

/**
 * A job's proof of work in viewing order: before photos, after photos, replaced parts, then the
 * customer's signature. Shared by the job page and the Review &amp; close list, so both show the same set.
 */
export function proofPhotos(jobId: string, detail: JobDetail): ViewerPhoto[] {
  const base = `/v1/controller/jobs/${jobId}`;
  const photos = detail.photos ?? [];
  const before = photos.filter((p) => p.phase === 'BEFORE');
  const after = photos.filter((p) => p.phase === 'AFTER');
  const parts = photos.filter((p) => p.phase === 'PART');
  const shown: ViewerPhoto[] = [
    ...before.map((p, i) => ({
      src: `${base}/photos/${p.id}`,
      caption: `Before the work, photo ${i + 1} of ${before.length}`,
    })),
    ...after.map((p, i) => ({
      src: `${base}/photos/${p.id}`,
      caption: `After the work, photo ${i + 1} of ${after.length}`,
    })),
    ...parts.map((p, i) => ({
      src: `${base}/photos/${p.id}`,
      caption: `Replaced part, photo ${i + 1} of ${parts.length}`,
    })),
  ];
  const signOff = detail.signOff;
  if (signOff?.hasSignature) {
    shown.push({ src: `${base}/signature`, caption: `Signed by ${signOff.customerName}` });
  }
  return shown;
}
