package silver.solutions.techconnect.dto.request.technician;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import silver.solutions.techconnect.entity.JobStatus;

/**
 * Moving a job one step on (FR-06). Only a step allowed from where the job is takes effect;
 * {@code reason} is required for {@code ON_HOLD} and shown to the controller. The phone's position
 * is optional and only used on arrival, to work out how far the technician travelled.
 */
public record UpdateJobStatusRequest(
        @NotNull JobStatus status,
        @Size(max = 500) String reason,
        @DecimalMin("-90") @DecimalMax("90") Double latitude,
        @DecimalMin("-180") @DecimalMax("180") Double longitude) {
}
