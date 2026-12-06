import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { JobStatus, JobSummary, PageResponse, PhotoPhase } from '../controller/controller.models';
import {
  Coordinates,
  DispatchAnswer,
  DispatchOffer,
  JobReport,
  MyAvailability,
  MyJob,
  PushConfig,
} from './technician.models';

/**
 * Client for the TECHNICIAN-only `/api/v1/technician` endpoints. Every call is about the
 * signed-in technician; the server takes who that is from the token, never from the request.
 */
@Injectable({ providedIn: 'root' })
export class TechnicianApiService {
  private readonly http = inject(HttpClient);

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
    return this.http.get<JobSummary[]>('/v1/technician/jobs');
  }

  /** Finished jobs (submitted or closed), newest first, a page at a time. */
  pastJobs(page: number, size = 20): Observable<PageResponse<JobSummary>> {
    return this.http.get<PageResponse<JobSummary>>('/v1/technician/jobs/past', {
      params: { page, size },
    });
  }

  myJob(jobId: string): Observable<MyJob> {
    return this.http.get<MyJob>(`/v1/technician/jobs/${jobId}`);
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
  ): Observable<MyJob> {
    return this.http.put<MyJob>(`/v1/technician/jobs/${jobId}/status`, {
      status,
      reason,
      latitude: at?.latitude ?? null,
      longitude: at?.longitude ?? null,
    });
  }

  /** A before or after photo for the job card. 409 if it's too early, or there are enough. */
  addPhoto(jobId: string, phase: PhotoPhase, photo: Blob): Observable<MyJob> {
    const form = new FormData();
    form.append('file', photo, phase === 'BEFORE' ? 'before.jpg' : 'after.jpg');
    return this.http.post<MyJob>(`/v1/technician/jobs/${jobId}/photos`, form, {
      params: { phase },
    });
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

  /** Locks the job for the controller's review. 409 unless the work is complete. */
  submitReport(jobId: string, report: JobReport): Observable<MyJob> {
    return this.http.post<MyJob>(`/v1/technician/jobs/${jobId}/submit`, report);
  }
}
