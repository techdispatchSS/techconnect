package silver.solutions.techconnect.dto.response.controller;

import java.time.Instant;
import java.util.UUID;
import silver.solutions.techconnect.entity.IncidentPriority;
import silver.solutions.techconnect.entity.JobStatus;

/**
 * One job as a row in Active jobs or Review &amp; close: who is on what, and where it stands.
 *
 * <p>{@code photoCount} is how many before and after photos the job card holds.
 * {@code signedOff} is true when the customer signed, false when the technician recorded why
 * they couldn't, and null when the report has no sign-off yet.
 */
public record JobSummaryResponse(
        UUID id,
        UUID incidentId,
        String ticketRef,
        String clientName,
        String siteAddress,
        IncidentPriority priority,
        Instant slaDueAt,
        boolean overdue,
        UUID technicianId,
        String technicianName,
        JobStatus status,
        Instant acceptedAt,
        Instant arrivedAt,
        Instant startedAt,
        Instant completedAt,
        Instant submittedAt,
        Instant closedAt,
        int photoCount,
        Boolean signedOff) {
}
