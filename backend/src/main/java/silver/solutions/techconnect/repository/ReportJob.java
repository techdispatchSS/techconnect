package silver.solutions.techconnect.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import silver.solutions.techconnect.entity.DistanceSource;
import silver.solutions.techconnect.entity.JobStatus;

/** What the report needs of a job. */
public record ReportJob(
        UUID technicianId,
        JobStatus status,
        Instant createdAt,
        Instant arrivedAt,
        Instant completedAt,
        Instant submittedAt,
        Instant closedAt,
        BigDecimal labourHours,
        Integer travelMinutes,
        Integer onSiteMinutes,
        BigDecimal travelDistanceKm,
        DistanceSource travelDistanceSource) {
}
