package silver.solutions.techconnect.entity;

/** The kinds of thing recorded in a ticket's history ({@code incident_events}, FR-09). */
public enum IncidentEventType {
    INCIDENT_LOGGED,
    INCIDENT_RECEIVED,
    DISPATCH_SENT,
    DISPATCH_RESENT,
    DISPATCH_ACCEPTED,
    DISPATCH_DECLINED,
    DISPATCH_EXPIRED,
    INCIDENT_CLOSED,
    /** A technician reported that the work needs another visit (#90). */
    RETURN_VISIT_REQUESTED,
    /** A controller took the job off its technician (#93). */
    JOB_WITHDRAWN,
    /** A controller sent the technician on the job a note (#93). */
    TECHNICIAN_NOTE_SENT
}
