package silver.solutions.techconnect.entity;

/** What a technician is being told (#93, and #92's expiry reminders). */
public enum TechnicianAlertType {
    /** A job they held was taken off them and went back to the queue. */
    JOB_CANCELLED,
    /** A job they held was taken off them to go to someone else. */
    JOB_REASSIGNED,
    /** The details of a job they hold changed (the site, access, contacts). */
    JOB_CHANGED,
    /** The controller sent them a note about a job they hold. */
    CONTROLLER_NOTE,
    /** One of their documents expires soon. */
    DOCUMENT_EXPIRING
}
