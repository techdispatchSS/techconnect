package silver.solutions.techconnect.dto.response.controller;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import silver.solutions.techconnect.entity.DistanceSource;
import silver.solutions.techconnect.entity.JobStatus;
import silver.solutions.techconnect.entity.PhotoPhase;
import silver.solutions.techconnect.entity.ReturnVisitReason;

/**
 * Everything the controller needs to follow a job and, once the technician has submitted it,
 * to review and close it: the incident, the technician's report, and the full status history.
 */
public record JobDetailResponse(
        JobSummaryResponse job,
        String contactName,
        String contactPhone,
        /** Where the site is, for navigation. Null unless the incident was located. */
        Double siteLatitude,
        Double siteLongitude,
        String issueType,
        String description,
        String jobType,
        String notesForTechnician,
        String resolutionNotes,
        String rootCause,
        String recommendations,
        BigDecimal labourHours,
        List<Part> parts,
        String closingNotes,
        String closedByName,
        /** Oldest first, so it reads as a timeline. */
        List<HistoryEntry> history,
        /** Whether the controller can close it now: the technician has submitted their report. */
        boolean canClose,
        /** Before and after photos, oldest first. The images themselves are fetched one by one. */
        List<Photo> photos,
        /** Null until the report is submitted (and for a demo report, which has none). */
        SignOff signOff,
        Travel travel,
        /** Set when the technician said the work needs another visit (#90). */
        ReturnVisit returnVisit) {

    /**
     * {@code takenAfterWork} is true for a "before" photo that arrived once the work was already
     * complete, so the controller can weigh it accordingly.
     */
    public record Photo(UUID id, PhotoPhase phase, Instant uploadedAt, boolean takenAfterWork) {
    }

    /**
     * Either {@code customerName} and a signature (fetched from its own endpoint when
     * {@code hasSignature}), or {@code waivedReason}. {@code signedAt} is the server's time.
     */
    public record SignOff(
            String customerName, boolean hasSignature, String waivedReason, Instant signedAt) {
    }

    /**
     * Travel and time on site, measured from the status changes. {@code distanceSource} says
     * whether {@code distanceKm} is a road route or a straight line; {@code routeDriveMinutes}
     * is the routing service's estimate, null for a straight line.
     */
    public record Travel(
            Integer travelMinutes,
            Integer onSiteMinutes,
            int onHoldMinutes,
            BigDecimal distanceKm,
            DistanceSource distanceSource,
            Integer routeDriveMinutes) {
    }

    /** The same, without the site contact: for a technician once the job is no longer theirs to work. */
    public JobDetailResponse withoutContact() {
        return new JobDetailResponse(job, null, null, siteLatitude, siteLongitude, issueType,
                description, jobType, notesForTechnician, resolutionNotes, rootCause, recommendations,
                labourHours, parts, closingNotes, closedByName, history, canClose, photos, signOff,
                travel, returnVisit);
    }

    public record Part(String name, int quantity, String serialNumber, String partNumber) {
    }

    /** Why the technician has to go back, and what they said the next visit needs. */
    public record ReturnVisit(ReturnVisitReason reason, String notes) {
    }

    public record HistoryEntry(
            JobStatus status,
            JobStatus previousStatus,
            String reason,
            UUID changedById,
            String changedByName,
            Instant changedAt) {
    }
}
