import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map, of, tap, throwError } from 'rxjs';

import { JobStatus, JobSummary, PageResponse, PhotoPhase } from '../controller/controller.models';
import {
  Coordinates,
  DispatchAnswer,
  DispatchOffer,
  DocumentUpload,
  JobReport,
  MyAvailability,
  MyJob,
  MyWeek,
  PushConfig,
  TechnicianAlerts,
  TechnicianDocument,
  TicketFile,
} from './technician.models';
import { OfflineCache } from './offline/offline-cache';

/** The header that makes an action safe to send twice (#88): a repeat is done only once. */
export const IDEMPOTENCY_KEY = 'Idempotency-Key';

/** No answer at all: offline, or the server couldn't be reached. */
export function isUnreachable(error: unknown): boolean {
  return error instanceof HttpErrorResponse && error.status === 0;
}

/**
 * The phone has signal but the server is down for now: a restart or a deploy, answered for it by
 * the proxy or load balancer in front.
 */
export function isServerAway(error: unknown): boolean {
  return error instanceof HttpErrorResponse && [502, 503, 504].includes(error.status);
}

/**
 * Client for the TECHNICIAN-only `/api/v1/technician` endpoints. Every call is about the
 * signed-in technician; the server takes who that is from the token, never from the request.
 */
@Injectable({ providedIn: 'root' })
export class TechnicianApiService {
  private readonly http = inject(HttpClient);
  private readonly cache = inject(OfflineCache);

  availability(): Observable<MyAvailability> {
    return this.http.get<MyAvailability>('/v1/technician/availability');
  }

  /** On or off duty (T-14). 409 while they hold a job that isn't complete yet. */
  setAvailable(available: boolean): Observable<MyAvailability> {
    return this.http.put<MyAvailability>('/v1/technician/availability', { available });
  }

  /** FR-05: sent when the app opens or comes back to the foreground. */
  reportLocation(coordinates: Coordinates): Observable<MyAvailability> {
    return this.http.put<MyAvailability>('/v1/technician/location', coordinates);
  }

  /** Offers still inside their window that I haven't answered, soonest to lapse first. */
  offers(): Observable<DispatchOffer[]> {
    return this.http.get<DispatchOffer[]>('/v1/technician/dispatches');
  }

  /** 409 with a reason when it was taken, has lapsed, or was already answered. */
  accept(dispatchId: string): Observable<DispatchAnswer> {
    return this.http.post<DispatchAnswer>(`/v1/technician/dispatches/${dispatchId}/accept`, null);
  }

  decline(dispatchId: string): Observable<DispatchAnswer> {
    return this.http.post<DispatchAnswer>(`/v1/technician/dispatches/${dispatchId}/decline`, null);
  }

  /** Everything in hand, then the most recent finished ones. */
  myJobs(): Observable<JobSummary[]> {
    return this.readThrough('jobs', this.http.get<JobSummary[]>('/v1/technician/jobs'));
  }

  /** Finished jobs (submitted or closed), newest first, a page at a time. */
  /** "My week" (#91), with weeks drawn in the phone's own time zone. */
  myWeek(): Observable<MyWeek> {
    const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
    return this.http.get<MyWeek>('/v1/technician/week', { params: zone ? { zone } : {} });
  }

  pastJobs(page: number, size = 20): Observable<PageResponse<JobSummary>> {
    return this.http.get<PageResponse<JobSummary>>('/v1/technician/jobs/past', {
      params: { page, size },
    });
  }

  myJob(jobId: string): Observable<MyJob> {
    return this.readThrough(`job:${jobId}`, this.http.get<MyJob>(`/v1/technician/jobs/${jobId}`));
  }

  /** The files on the job's Freshdesk ticket (#87). Their links expire: fetch, then open. */
  ticketFiles(jobId: string): Observable<TicketFile[]> {
    return this.http.get<TicketFile[]>(`/v1/technician/jobs/${jobId}/ticket-files`);
  }

  /**
   * One step on. 409 if it isn't allowed from where the job is; ON_HOLD needs a reason. The
   * phone's position, when given on arrival, measures how far the technician travelled.
   */
  updateJobStatus(
    jobId: string,
    status: JobStatus,
    reason?: string,
    at?: Coordinates | null,
    sent?: { readonly key: string; readonly occurredAt?: string },
  ): Observable<MyJob> {
    return this.http
      .put<MyJob>(
        `/v1/technician/jobs/${jobId}/status`,
        {
          status,
          reason,
          latitude: at?.latitude ?? null,
          longitude: at?.longitude ?? null,
          ...(sent?.occurredAt ? { occurredAt: sent.occurredAt } : {}),
        },
        sent ? { headers: { [IDEMPOTENCY_KEY]: sent.key } } : {},
      )
      .pipe(tap((job) => this.remember(job)));
  }

  /** A before or after photo for the job card. 409 if it's too early, or there are enough. */
  addPhoto(jobId: string, phase: PhotoPhase, photo: Blob, key?: string): Observable<MyJob> {
    const form = new FormData();
    form.append('file', photo, phase === 'BEFORE' ? 'before.jpg' : 'after.jpg');
    return this.http
      .post<MyJob>(`/v1/technician/jobs/${jobId}/photos`, form, {
        params: { phase },
        ...(key ? { headers: { [IDEMPOTENCY_KEY]: key } } : {}),
      })
      .pipe(tap((job) => this.remember(job)));
  }

  /** Until the card is submitted. */
  removePhoto(jobId: string, photoId: string): Observable<MyJob> {
    return this.http.delete<MyJob>(`/v1/technician/jobs/${jobId}/photos/${photoId}`);
  }

  pushConfig(): Observable<PushConfig> {
    return this.http.get<PushConfig>('/v1/technician/push/config');
  }

  /** Job alerts on this device. A token follows whoever registers it last. */
  registerPushDevice(token: string): Observable<void> {
    return this.http.put<void>('/v1/technician/push/devices', { token, platform: 'WEB' });
  }

  unregisterPushDevice(token: string): Observable<void> {
    return this.http.post<void>('/v1/technician/push/devices/unregister', { token });
  }

  /** Their recent alerts and unread count (#93). */
  alerts(): Observable<TechnicianAlerts> {
    return this.http.get<TechnicianAlerts>('/v1/technician/alerts');
  }

  markAlertRead(alertId: string): Observable<TechnicianAlerts> {
    return this.http.post<TechnicianAlerts>(`/v1/technician/alerts/${alertId}/read`, null);
  }

  markAllAlertsRead(): Observable<TechnicianAlerts> {
    return this.http.post<TechnicianAlerts>('/v1/technician/alerts/read', null);
  }

  /** Their current documents (#92), expired and expiring first. */
  documents(): Observable<TechnicianDocument[]> {
    return this.http.get<TechnicianDocument[]>('/v1/technician/documents');
  }

  /** Adds a document, or a renewal of one. The server checks the file like an application's. */
  uploadDocument(
    upload: DocumentUpload,
    file: Blob,
    filename: string,
  ): Observable<TechnicianDocument> {
    const form = new FormData();
    form.append('file', file, filename);
    form.append('kind', upload.kind);
    form.append('title', upload.title);
    if (upload.manufacturer) {
      form.append('manufacturer', upload.manufacturer);
    }
    if (upload.expiresOn) {
      form.append('expiresOn', upload.expiresOn);
    }
    if (upload.renews) {
      form.append(
        upload.renews.source === 'APPLICATION' ? 'replacesApplicationDocumentId' : 'replacesId',
        upload.renews.id,
      );
    }
    return this.http.post<TechnicianDocument>('/v1/technician/documents', form);
  }

  /** Downloads one of their documents: the server only ever sends them as attachments. */
  downloadDocument(document: TechnicianDocument): Observable<void> {
    return this.http
      .get(`/v1/technician/documents/${document.source}/${document.id}/file`, {
        responseType: 'blob',
      })
      .pipe(
        map((blob) => {
          const url = URL.createObjectURL(blob);
          const link = window.document.createElement('a');
          link.href = url;
          link.download = document.filename;
          link.rel = 'noopener';
          link.click();
          setTimeout(() => URL.revokeObjectURL(url), 10_000);
        }),
      );
  }

  /** Locks the job for the controller's review. 409 unless the work is complete. */
  submitReport(jobId: string, report: JobReport, key?: string): Observable<MyJob> {
    return this.http
      .post<MyJob>(
        `/v1/technician/jobs/${jobId}/submit`,
        report,
        key ? { headers: { [IDEMPOTENCY_KEY]: key } } : {},
      )
      .pipe(tap((job) => this.remember(job)));
  }

  /** The last copy of a job this phone saw, for when there is no signal (#88). */
  lastSeen(jobId: string): MyJob | null {
    return this.cache.get<MyJob>(`job:${jobId}`);
  }

  private remember(job: MyJob): void {
    this.cache.set(`job:${job.detail.job.id}`, job);
  }

  /**
   * Keeps the last good answer, and gives it back when the phone can't reach the server or the
   * server is down, so the job list and an open job can still be read.
   */
  private readThrough<T>(key: string, request: Observable<T>): Observable<T> {
    return request.pipe(
      tap((value) => this.cache.set(key, value)),
      catchError((error: unknown) => {
        const cached = isUnreachable(error) || isServerAway(error) ? this.cache.get<T>(key) : null;
        return cached !== null ? of(cached) : throwError(() => error);
      }),
    );
  }
}
