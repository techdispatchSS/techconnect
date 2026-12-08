package silver.solutions.techconnect.dto.response.controller;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import silver.solutions.techconnect.entity.IncidentPriority;
import silver.solutions.techconnect.entity.IncidentStatus;
import silver.solutions.techconnect.entity.ReturnVisitReason;

public record IncidentResponse(
        UUID id,
        String ticketRef,
        String clientName,
        String siteAddress,
        Double siteLatitude,
        Double siteLongitude,
        String issueType,
        IncidentPriority priority,
        String sla,
        IncidentStatus status,
        boolean overdue,
        String contactName,
        String contactPhone,
        String description,
        String additionalNotes,
        /** Site notes the controller keeps for technicians (#87). */
        String accessNotes,
        String infrastructureType,
        String inventoryNotes,
        Instant slaDueAt,
        Instant createdAt,
        List<String> requiredSkills,
        /** Whether any dispatch has ever been created for this incident. Status alone can't
         * say: an OVERDUE incident may or may not have one, and the dashboard needs to offer
         * "Create dispatch" versus "View progress" accordingly. */
        boolean hasDispatch,
        /** The latest dispatch and how it stands; null if none has been sent. */
        DispatchSummary dispatch,
        /** Set while a visit has asked for a return visit and none has been dispatched (#90). */
        ReturnVisit returnVisit) {

    /** Why the last visit couldn't finish, what it said the next one needs, and when. */
    public record ReturnVisit(UUID jobId, ReturnVisitReason reason, String notes, Instant requestedAt) {
    }
}
