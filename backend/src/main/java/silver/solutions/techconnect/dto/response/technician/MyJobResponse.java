package silver.solutions.techconnect.dto.response.technician;

import java.time.Instant;
import java.util.List;
import silver.solutions.techconnect.dto.response.controller.JobDetailResponse;
import silver.solutions.techconnect.entity.JobStatus;

/**
 * A job as its technician sees it: the same record the controller follows, plus the steps
 * they can take from here, so the app offers exactly what the server will accept; who they can
 * call about it (#86); and what is known about the site (#87).
 */
public record MyJobResponse(
        JobDetailResponse detail,
        List<JobStatus> nextSteps,
        /** Empty once the job is submitted or closed: contact details are for the work. */
        List<Contact> contacts,
        Site site) {

    public enum ContactRole {
        /** The person to see on site, from the ticket. */
        SITE,
        /** The controller who sent the job. */
        CONTROLLER,
        /** The control room's line, when one is configured. */
        CONTROL_ROOM
    }

    /**
     * {@code phone} as recorded, for a call or text; {@code whatsapp} the same number in full
     * international form (digits only), for a WhatsApp link, or null if it can't be worked out.
     */
    public record Contact(ContactRole role, String name, String phone, String whatsapp) {
    }

    /**
     * The controller's notes on the site, the contact the dispatch named, whether the ticket's
     * files can be listed, and the latest earlier visits to the same address.
     */
    public record Site(
            String accessNotes,
            String infrastructureType,
            String inventoryNotes,
            String additionalNotes,
            String dispatchSiteContact,
            boolean hasTicketFiles,
            List<PreviousVisit> previousVisits) {
    }

    /** {@code byYou} when the technician asking did it themselves. */
    public record PreviousVisit(
            Instant visitedAt,
            String technicianName,
            boolean byYou,
            JobStatus status,
            String resolutionNotes,
            String rootCause,
            String recommendations) {
    }

    /** A file on the job's Freshdesk ticket; the link is Freshdesk's own and expires. */
    public record TicketFile(String name, String contentType, long size, String url) {
    }
}
