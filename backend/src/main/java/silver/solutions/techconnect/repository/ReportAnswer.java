package silver.solutions.techconnect.repository;

import java.time.Instant;
import java.util.UUID;
import silver.solutions.techconnect.entity.DispatchResponseStatus;

/** What the report needs of a technician's answer to a dispatch, with when that dispatch was sent. */
public record ReportAnswer(
        UUID technicianId, DispatchResponseStatus response, Instant respondedAt, Instant sentAt) {
}
