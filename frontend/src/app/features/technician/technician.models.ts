import { JobDetail, JobStatus } from '../controller/controller.models';

/** PRD §8.5 — ON_JOB is set by the system on accepting a dispatch, never by the technician. */
export type TechnicianStatus = 'AVAILABLE' | 'ON_JOB' | 'OFFLINE';

/** `GET/PUT /api/v1/technician/availability` and `PUT /api/v1/technician/location`. */
export interface MyAvailability {
  readonly status: TechnicianStatus;
  /** Holding a job that isn't complete yet; the status can't be changed until it is. */
  readonly onJob: boolean;
  readonly lastLatitude: number | null;
  readonly lastLongitude: number | null;
  readonly lastLocationAt: string | null;
}

export interface Coordinates {
  readonly latitude: number;
  readonly longitude: number;
}

export type DispatchType = 'BROADCAST' | 'ASSIGN';
export type IncidentPriority = 'HIGH' | 'MEDIUM' | 'LOW';

/** `GET /api/v1/technician/dispatches` — a job offered to me, waiting on my answer (FR-04). */
export interface DispatchOffer {
  readonly dispatchId: string;
  /** BROADCAST went to several technicians: the first to accept gets it. */
  readonly dispatchType: DispatchType;
  readonly expiresAt: string;
  readonly ticketRef: string | null;
  readonly clientName: string;
  readonly siteAddress: string | null;
  readonly priority: IncidentPriority | null;
  readonly sla: string | null;
  readonly issueType: string | null;
  readonly description: string | null;
  readonly jobType: string | null;
  readonly requiredSkills: string | null;
  readonly notesForTechnician: string | null;
  /** From my last shared location; null if either end has no position. */
  readonly distanceKm: number | null;
}

export interface DispatchAnswer {
  readonly dispatchId: string;
  readonly outcome: 'ACCEPTED' | 'DECLINED';
  /** The job an accept opened; null on a decline. */
  readonly jobId: string | null;
}

/** `POST /api/v1/technician/jobs/{id}/submit` — the job card (FR-06). */
export interface JobReport {
  readonly resolutionNotes: string;
  readonly rootCause: string;
  readonly recommendations: string | null;
  readonly labourHours: number;
  readonly parts: readonly {
    readonly name: string;
    readonly quantity: number;
    readonly serialNumber: string | null;
  }[];
  readonly signOff: JobSignOff;
}

/**
 * The customer's sign-off: their name and finger signature (a PNG data URL), or the reason no
 * customer could sign.
 */
export interface JobSignOff {
  readonly customerName: string | null;
  readonly signaturePng: string | null;
  readonly customerUnavailableReason: string | null;
}

/** `GET /api/v1/technician/push/config` — null values unless enabled. None of this is secret. */
export interface PushConfig {
  readonly enabled: boolean;
  readonly apiKey: string;
  readonly projectId: string;
  readonly messagingSenderId: string;
  readonly appId: string;
  readonly vapidKey: string;
}

/** `GET /api/v1/technician/jobs/{id}` — my job, and the steps the server will accept from here. */
export interface MyJob {
  readonly detail: JobDetail;
  readonly nextSteps: readonly JobStatus[];
}
