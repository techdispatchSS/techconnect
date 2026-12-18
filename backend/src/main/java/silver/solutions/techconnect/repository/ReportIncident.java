package silver.solutions.techconnect.repository;

import java.time.Instant;
import silver.solutions.techconnect.entity.IncidentPriority;

/** What the report needs of an incident: a year of whole ones does not fit in memory several times over. */
public record ReportIncident(Instant createdAt, Instant closedAt, Instant slaDueAt, IncidentPriority priority) {
}
