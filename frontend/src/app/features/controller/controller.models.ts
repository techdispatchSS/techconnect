/** Mirrors the backend `IncidentPriority`/`IncidentStatus`/`DispatchType` enums (FR-02–FR-04). */
export type IncidentPriority = 'HIGH' | 'MEDIUM' | 'LOW';
export type IncidentStatus = 'NEW' | 'IN_PROGRESS' | 'ON_HOLD' | 'OVERDUE' | 'CLOSED';
export type DispatchType = 'BROADCAST' | 'ASSIGN';
/** WITHDRAWN: accepted, then taken off the technician by a controller (#93). */
export type DispatchLifecycleStatus = 'PENDING' | 'ACCEPTED' | 'EXPIRED' | 'WITHDRAWN';
export type DispatchResponseStatus = 'PENDING' | 'ACCEPTED' | 'DECLINED' | 'NO_RESPONSE';
export type TechnicianAvailability = 'AVAILABLE' | 'ON_JOB' | 'OFFLINE';

/** PRD §8.2's pagination envelope — redefined per feature rather than shared, matching
 * `admin.models.ts`'s own `PageResponse<T>`. */
export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** Who is dispatching an incident right now, and until when their hold lasts unrenewed. */
export interface IncidentLock {
  byId: string;
  byName: string;
  expiresAt: string;
}

export interface Incident {
  id: string;
  ticketRef: string;
  clientName: string;
  siteAddress: string | null;
  siteLatitude: number | null;
  siteLongitude: number | null;
  issueType: string | null;
  priority: IncidentPriority | null;
  sla: string | null;
  status: IncidentStatus;
  overdue: boolean;
  contactName: string | null;
  contactPhone: string | null;
  description: string | null;
  additionalNotes: string | null;
  /** Site notes kept for technicians (#87). */
  accessNotes: string | null;
  infrastructureType: string | null;
  inventoryNotes: string | null;
  slaDueAt: string | null;
  createdAt: string;
  requiredSkills: string[];
  /** True once any dispatch has been created — what decides "Create dispatch" versus "View
   * progress", since an OVERDUE (or any other) status doesn't say either way. */
  hasDispatch: boolean;
  /** Where the latest dispatch stands — who it went to and who has answered. Null if none sent. */
  dispatch: DispatchSummary | null;
  /** Set while a visit has asked for a return visit and none has been dispatched (#90). */
  returnVisit: IncidentReturnVisit | null;
}

/** Why someone has to go back to site (#90). */
export type ReturnVisitReason = 'PARTS' | 'ACCESS' | 'SPECIALIST' | 'OTHER';

export const RETURN_VISIT_LABELS: Readonly<Record<ReturnVisitReason, string>> = {
  PARTS: 'Waiting for parts',
  ACCESS: 'No access to site',
  SPECIALIST: 'Needs a specialist',
  OTHER: 'Other',
};

export interface ReturnVisit {
  reason: ReturnVisitReason;
  notes: string;
}

export interface IncidentReturnVisit extends ReturnVisit {
  jobId: string;
  requestedAt: string;
}

/** Mirrors the backend `DispatchSummary`: the state a ticket shows after a dispatch goes out. */
export interface DispatchSummary {
  id: string;
  type: DispatchType;
  status: DispatchLifecycleStatus;
  sentAt: string;
  expiresAt: string;
  /** Technicians it was sent to. */
  invited: number;
  /** Of those, how many have not answered. */
  pending: number;
  declined: number;
  /** Never answered before it lapsed, or the job went to someone else first. */
  noResponse: number;
  acceptedTechnicianName: string | null;
  /** Times technicians have been notified, the first send included. */
  notificationCount: number;
  lastNotifiedAt: string | null;
}

export interface ResendResult {
  notified: number;
  notificationCount: number;
  lastNotifiedAt: string;
}

export interface IncidentKpis {
  newCount: number;
  unassignedCount: number;
  inProgressCount: number;
  overdueCount: number;
}

export interface IncidentListFilters {
  status?: IncidentStatus;
  priority?: IncidentPriority;
  unassigned?: boolean;
  q: string;
  page: number;
  size: number;
}

export interface TechnicianCandidate {
  id: string;
  name: string;
  /** Out of 100: the four parts of scoreBreakdown added up. */
  score: number;
  scoreBreakdown: ScoreBreakdown;
  distanceKm: number | null;
  latitude: number | null;
  longitude: number | null;
  matchedSkills: number;
  totalRequiredSkills: number;
  completedJobCount: number;
  /** Share of settled offers accepted over the last 90 days; null until there are enough. */
  acceptRatePercent: number | null;
  status: TechnicianAvailability;
}

/** Skills (up to 40), availability (35), track record (15) and distance (10). */
export interface ScoreBreakdown {
  skills: number;
  availability: number;
  trackRecord: number;
  distance: number;
}

export interface CreateDispatchRequest {
  incidentId: string;
  dispatchType: DispatchType;
  jobType: string | null;
  requiredSkills: string[];
  requiredCertifications: string[];
  slaResponse: string | null;
  siteContact: string | null;
  notesForTechnician: string | null;
  technicianIds: string[];
}

export interface DispatchCreateResponse {
  id: string;
  incidentId: string;
  dispatchType: DispatchType;
  status: DispatchLifecycleStatus;
  expiresAt: string;
  invitedTechnicianIds: string[];
}

export interface DispatchResponseEntry {
  technicianId: string;
  technicianName: string;
  response: DispatchResponseStatus;
  respondedAt: string | null;
}

/**
 * The ticket progress view: the incident, the most recent dispatch sent for it, and how every
 * invited technician has responded so far. Once accepted it names the job, whose own page has
 * the on-site timeline.
 */
export interface IncidentProgress {
  incident: Incident;
  dispatchId: string;
  dispatchType: DispatchType;
  dispatchStatus: DispatchLifecycleStatus;
  jobType: string | null;
  requiredSkills: string[];
  requiredCertifications: string[];
  slaResponse: string | null;
  siteContact: string | null;
  notesForTechnician: string | null;
  dispatchCreatedAt: string;
  dispatchExpiresAt: string;
  responses: DispatchResponseEntry[];
  acceptedTechnicianName: string | null;
  /** The job opened when it was accepted, and where it stands; null before that. */
  jobId: string | null;
  jobStatus: JobStatus | null;
}

/** One line of a ticket's history (FR-09). `actorName` is null when the system did it. */
export interface IncidentEvent {
  id: string;
  type:
    | 'INCIDENT_LOGGED'
    | 'INCIDENT_RECEIVED'
    | 'DISPATCH_SENT'
    | 'DISPATCH_RESENT'
    | 'DISPATCH_ACCEPTED'
    | 'DISPATCH_DECLINED'
    | 'DISPATCH_EXPIRED'
    | 'INCIDENT_CLOSED'
    | 'RETURN_VISIT_REQUESTED'
    | 'JOB_WITHDRAWN'
    | 'TECHNICIAN_NOTE_SENT';
  actorName: string | null;
  summary: string;
  at: string;
}

/** An incident the Controller logs by hand (a phone call). Mirrors `CreateIncidentRequest`. */
export interface CreateIncidentRequest {
  clientName: string;
  siteAddress: string | null;
  siteLatitude: number | null;
  siteLongitude: number | null;
  contactName: string | null;
  contactPhone: string | null;
  issueType: string | null;
  priority: IncidentPriority;
  /** Response target in hours; the server derives one from the priority when omitted. */
  slaHours: number | null;
  description: string | null;
  additionalNotes: string | null;
  /** How to get in on site, for the technician (#87). */
  accessNotes: string | null;
}

/** How the Freshdesk connection stands. `simulation` also gates the demo-only controls. */
export interface FreshdeskStatus {
  mode: 'LIVE' | 'SIMULATED' | 'NOT_CONNECTED';
  simulation: boolean;
  lastSyncAt: string | null;
  lastSuccessAt: string | null;
  lastError: string | null;
  /** What happens to updates for Freshdesk tickets: DEMO records and shows them, never sends. */
  pushMode: FreshdeskPushMode;
}

export type FreshdeskPushMode = 'OFF' | 'DEMO' | 'LIVE';

/** One update for an incident's Freshdesk ticket: a private note, or resolving the ticket. */
export interface FreshdeskUpdate {
  id: number;
  event:
    | 'DISPATCH_SENT'
    | 'DISPATCH_ACCEPTED'
    | 'DISPATCH_EXPIRED'
    | 'JOB_PROGRESS'
    | 'REPORT_SUBMITTED'
    | 'JOB_CLOSED';
  action: 'NOTE' | 'RESOLVE';
  body: string | null;
  /** DEMO: recorded only, never sent to Freshdesk. */
  delivery: 'DEMO' | 'PENDING' | 'SENT' | 'FAILED';
  lastError: string | null;
  createdAt: string;
  sentAt: string | null;
}

export interface SimulatedTicket {
  ticketId: string;
  created: number;
  updated: number;
}

export interface DispatchAnswer {
  dispatchId: string;
  outcome: 'ACCEPTED' | 'DECLINED';
}

/** Mirrors the backend `JobStatus` (FR-05–FR-07). */
export type JobStatus =
  | 'EN_ROUTE'
  | 'ON_SITE'
  | 'WORK_STARTED'
  | 'ON_HOLD'
  | 'WORK_RESUMED'
  | 'COMPLETE'
  | 'SUBMITTED'
  | 'CLOSED'
  /** Taken off the technician by a controller before it was reported (#93). */
  | 'CANCELLED';

/** A tab on the job screens: what is being worked, what awaits sign-off, what is finished. */
export type JobStage = 'ACTIVE' | 'REVIEW' | 'CLOSED';

export const JOB_STATUS_LABELS: Record<JobStatus, string> = {
  EN_ROUTE: 'En route',
  ON_SITE: 'On site',
  WORK_STARTED: 'Work started',
  ON_HOLD: 'On hold',
  WORK_RESUMED: 'Work resumed',
  COMPLETE: 'Work complete',
  SUBMITTED: 'Report submitted',
  CLOSED: 'Closed',
  CANCELLED: 'Taken off the technician',
};

export interface JobSummary {
  id: string;
  incidentId: string;
  ticketRef: string | null;
  clientName: string | null;
  siteAddress: string | null;
  priority: IncidentPriority | null;
  slaDueAt: string | null;
  overdue: boolean;
  technicianId: string;
  technicianName: string;
  status: JobStatus;
  acceptedAt: string;
  arrivedAt: string | null;
  startedAt: string | null;
  completedAt: string | null;
  submittedAt: string | null;
  closedAt: string | null;
  /** Before and after photos on the job card. */
  photoCount: number;
  /** True: the customer signed. False: the technician said why not. Null: no sign-off yet. */
  signedOff: boolean | null;
}

export interface JobHistoryEntry {
  status: JobStatus;
  previousStatus: JobStatus | null;
  reason: string | null;
  changedById: string;
  changedByName: string;
  changedAt: string;
}

export interface JobDetail {
  job: JobSummary;
  contactName: string | null;
  contactPhone: string | null;
  /** Where the site is, for navigation; null unless the incident was located. */
  siteLatitude: number | null;
  siteLongitude: number | null;
  issueType: string | null;
  description: string | null;
  jobType: string | null;
  notesForTechnician: string | null;
  resolutionNotes: string | null;
  rootCause: string | null;
  recommendations: string | null;
  labourHours: number | null;
  parts: JobPart[];
  closingNotes: string | null;
  closedByName: string | null;
  /** Oldest first. */
  history: JobHistoryEntry[];
  canClose: boolean;
  /** Before and after photos, oldest first. Each image is fetched on its own. */
  photos: JobPhoto[];
  /** Null until the report is in, and for a demo report. */
  signOff: JobSignOff | null;
  travel: JobTravel;
  /** Set when the technician said the work needs another visit (#90). */
  returnVisit: ReturnVisit | null;
}

/** A part or material used on the job (#89). */
export interface JobPart {
  name: string;
  quantity: number;
  serialNumber: string | null;
  partNumber: string | null;
}

/** Before and after the work, or a replaced part's serial plate (#89). */
export type PhotoPhase = 'BEFORE' | 'AFTER' | 'PART';

export interface JobPhoto {
  id: string;
  phase: PhotoPhase;
  uploadedAt: string;
  /** A "before" photo that only arrived once the work was complete. */
  takenAfterWork: boolean;
  /**
   * Technician app only: a photo saved on the phone and not sent yet (#88), shown from this local
   * address. Never from the server.
   */
  localUrl?: string;
}

/** Either a name and a signature, or the reason nobody could sign. `signedAt` is the server's. */
export interface JobSignOff {
  customerName: string | null;
  hasSignature: boolean;
  waivedReason: string | null;
  signedAt: string;
}

/** ROAD: a driving route from Google; STRAIGHT_LINE: as the crow flies. */
export type DistanceSource = 'ROAD' | 'STRAIGHT_LINE';

/** Measured from the status changes. On site excludes time on hold. */
export interface JobTravel {
  travelMinutes: number | null;
  onSiteMinutes: number | null;
  onHoldMinutes: number;
  distanceKm: number | null;
  distanceSource: DistanceSource | null;
  /** Google's driving-time estimate for the route; null for a straight line. */
  routeDriveMinutes: number | null;
}

export interface JobCounts {
  active: number;
  review: number;
  closed: number;
}

export interface TechnicianRosterEntry {
  id: string;
  name: string;
  email: string;
  phone: string | null;
  accountStatus: 'PENDING_ACTIVATION' | 'ACTIVE' | 'DISABLED';
  availability: TechnicianAvailability;
  city: string | null;
  region: string | null;
  country: string | null;
  skills: string[];
  currentJob: {
    jobId: string;
    ticketRef: string | null;
    clientName: string | null;
    status: JobStatus;
  } | null;
  jobsClosed: number;
  lastSeenAt: string | null;
}

/** Mirrors the backend `ReportResponse`. A measure with nothing behind it is null, never 0. */
export interface Report {
  from: string;
  to: string;
  zone: string;
  incidents: { created: number; closed: number; open: number; overdueNow: number };
  sla: { withinSla: number; late: number; compliancePercent: number | null };
  dispatching: {
    dispatches: number;
    accepted: number;
    expired: number;
    invitations: number;
    accepts: number;
    declines: number;
    noResponses: number;
    averageMinutesToAccept: number | null;
    acceptRatePercent: number | null;
  };
  jobs: {
    opened: number;
    submitted: number;
    closed: number;
    averageHoursOnSite: number | null;
    averageLabourHours: number | null;
    averageHoursToClose: number | null;
  };
  /** Of the jobs created in the range. */
  travel: {
    averageTravelMinutes: number | null;
    averageOnSiteMinutes: number | null;
    averageDistanceKm: number | null;
    totalDistanceKm: number | null;
    roadDistances: number;
    straightLineDistances: number;
  };
  byPriority: {
    priority: IncidentPriority;
    created: number;
    closed: number;
    withinSla: number;
    late: number;
  }[];
  byTechnician: {
    technicianId: string;
    name: string;
    invited: number;
    accepted: number;
    declined: number;
    noResponse: number;
    jobs: number;
    jobsClosed: number;
    averageLabourHours: number | null;
    /** Totals over their jobs in the range. */
    travelHours: number | null;
    onSiteHours: number | null;
    distanceKm: number | null;
  }[];
  daily: { date: string; created: number; closed: number }[];
}

/** The queue's filter tabs — "Unassigned" and the KPI counts share one source of truth
 * (`IncidentKpis`), matching how the design mockup reuses the same numbers for both. */
export const QUEUE_TABS = ['New', 'Unassigned', 'In progress', 'Overdue'] as const;
export type QueueTab = (typeof QUEUE_TABS)[number];

export const PRIORITY_LABELS: Record<IncidentPriority, string> = {
  HIGH: 'High',
  MEDIUM: 'Medium',
  LOW: 'Low',
};
