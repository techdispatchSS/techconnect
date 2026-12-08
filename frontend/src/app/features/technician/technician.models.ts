import { JobDetail, JobStatus, ReturnVisit } from '../controller/controller.models';
import { DocumentKind } from '../../shared/expiring-documents/expiring-documents';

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
    readonly partNumber: string | null;
  }[];
  readonly signOff: JobSignOff;
  /** Set when the work isn't finished and someone has to go back (#90). */
  readonly returnVisit: ReturnVisit | null;
}

/** `GET /api/v1/technician/week` — "My week" (#91). */
export interface MyWeek {
  readonly zone: string;
  readonly periods: readonly MyWeekPeriod[];
  readonly trackRecord: TrackRecord;
}

export type MyWeekPeriodKey = 'THIS_WEEK' | 'LAST_WEEK' | 'THIS_MONTH';

/** Jobs taken on in the period, counted as the controller's report counts them. */
export interface MyWeekPeriod {
  readonly key: MyWeekPeriodKey;
  readonly from: string;
  readonly to: string;
  readonly offers: number;
  readonly accepted: number;
  readonly jobs: number;
  readonly jobsClosed: number;
  readonly onSiteHours: number | null;
  readonly travelHours: number | null;
  readonly distanceKm: number | null;
}

/** What the dispatch score's track record is built from, over the last `days` days. */
export interface TrackRecord {
  readonly days: number;
  readonly offersSettled: number;
  readonly offersAccepted: number;
  /** Null until there are `minOffersToJudge` settled offers. */
  readonly acceptancePercent: number | null;
  readonly minOffersToJudge: number;
  readonly jobsClosed: number;
  readonly points: number;
  readonly maxPoints: number;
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
  /** Who to call about it (#86). Empty once it is submitted or closed. */
  readonly contacts: readonly JobContact[];
  /** What is known about the site (#87). */
  readonly site: JobSite;
}

export type JobContactRole = 'SITE' | 'CONTROLLER' | 'CONTROL_ROOM';

/** `whatsapp` is the number in full international form, digits only, or null. */
export interface JobContact {
  readonly role: JobContactRole;
  readonly name: string | null;
  readonly phone: string;
  readonly whatsapp: string | null;
}

export interface JobSite {
  readonly accessNotes: string | null;
  readonly infrastructureType: string | null;
  readonly inventoryNotes: string | null;
  readonly additionalNotes: string | null;
  /** The site contact the controller named on the dispatch, as they wrote it. */
  readonly dispatchSiteContact: string | null;
  /** The job came from a Freshdesk ticket whose files can be listed. */
  readonly hasTicketFiles: boolean;
  /** The latest finished visits to the same address, newest first. */
  readonly previousVisits: readonly PreviousVisit[];
}

export interface PreviousVisit {
  readonly visitedAt: string;
  readonly technicianName: string;
  readonly byYou: boolean;
  readonly status: JobStatus;
  readonly resolutionNotes: string | null;
  readonly rootCause: string | null;
  readonly recommendations: string | null;
}

/** `GET /api/v1/technician/jobs/{id}/ticket-files` — Freshdesk's links expire; fetch, then open. */
export interface TicketFile {
  readonly name: string | null;
  readonly contentType: string | null;
  readonly size: number;
  readonly url: string;
}

/** What an alert is about (#93, and #92's expiry reminders). */
export type TechnicianAlertType =
  'JOB_CANCELLED' | 'JOB_REASSIGNED' | 'JOB_CHANGED' | 'CONTROLLER_NOTE' | 'DOCUMENT_EXPIRING';

/** Something the technician was told. Tapping it opens the job, or their documents. */
export interface TechnicianAlert {
  id: string;
  type: TechnicianAlertType;
  title: string;
  body: string | null;
  jobId: string | null;
  documentId: string | null;
  createdAt: string;
  read: boolean;
}

/** Their recent alerts, newest first, and how many they haven't read. */
export interface TechnicianAlerts {
  unread: number;
  alerts: TechnicianAlert[];
}

/** One of the technician's current documents (#92). */
export interface TechnicianDocument {
  id: string;
  /** Uploaded by them, or carried over from their application. */
  source: 'UPLOADED' | 'APPLICATION';
  kind: DocumentKind;
  title: string;
  manufacturer: string | null;
  /** The last day it is valid (yyyy-MM-dd), or null when it does not expire. */
  expiresOn: string | null;
  /** Counted in their own time zone; negative once expired. */
  daysLeft: number | null;
  state: 'NO_EXPIRY' | 'VALID' | 'EXPIRING' | 'EXPIRED';
  filename: string;
  contentType: string;
  sizeBytes: number;
  uploadedAt: string;
}

/** What the technician says about a document they upload. */
export interface DocumentUpload {
  kind: DocumentKind;
  title: string;
  manufacturer: string | null;
  expiresOn: string | null;
  /** The document this renews, if any. */
  renews: TechnicianDocument | null;
}
