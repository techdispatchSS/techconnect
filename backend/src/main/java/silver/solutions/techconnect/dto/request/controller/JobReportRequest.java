package silver.solutions.techconnect.dto.request.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/**
 * A technician's report on finished work (PRD FR-06), submitted from the technician app. Who
 * wrote it comes from the token, never from the request.
 */
public record JobReportRequest(
        @NotBlank @Size(max = 4000) String resolutionNotes,
        @NotBlank @Size(max = 2000) String rootCause,
        @Size(max = 2000) String recommendations,
        @NotNull @DecimalMin("0.0") @DecimalMax("999.99") BigDecimal labourHours,
        @Valid @Size(max = 50) List<Part> parts,
        /** Required from the technician app; the demo strip submits without one. */
        @Valid SignOff signOff) {

    /** The report without a customer sign-off (the demo strip's). */
    public JobReportRequest(
            String resolutionNotes,
            String rootCause,
            String recommendations,
            BigDecimal labourHours,
            List<Part> parts) {
        this(resolutionNotes, rootCause, recommendations, labourHours, parts, null);
    }

    /**
     * The customer's sign-off on the job card: their name and a finger signature drawn on the
     * phone (a PNG, base64, optionally as a {@code data:image/png;base64,} URL), or, when no
     * customer is there to sign, the reason why. The date is the server's, at submission.
     */
    public record SignOff(
            @Size(max = 200) String customerName,
            // About 1 MB of PNG once decoded: a signature drawn on a phone is far smaller.
            @Size(max = 1_400_000) String signaturePng,
            @Size(max = 500) String customerUnavailableReason) {
    }

    public record Part(
            @NotBlank @Size(max = 255) String name,
            @Min(1) @Max(10_000) int quantity,
            @Size(max = 128) String serialNumber) {
    }
}
