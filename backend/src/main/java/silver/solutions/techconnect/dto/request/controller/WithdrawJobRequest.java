package silver.solutions.techconnect.dto.request.controller;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Takes a job off its technician (#93). {@code reassign} says it is going to someone else, which
 * is what the technician is told; either way the incident goes back to be dispatched again.
 */
public record WithdrawJobRequest(@NotBlank @Size(max = 500) String reason, boolean reassign) {
}
