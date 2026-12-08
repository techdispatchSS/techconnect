package silver.solutions.techconnect.dto.response.technician;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import silver.solutions.techconnect.entity.DocumentKind;

/**
 * One of a technician's current documents (#92): uploaded by them, or carried over from their
 * application. {@code daysLeft} is counted in their own time zone, and negative once expired.
 */
public record TechnicianDocumentResponse(
        UUID id,
        Source source,
        DocumentKind kind,
        String title,
        String manufacturer,
        LocalDate expiresOn,
        Long daysLeft,
        ExpiryState state,
        String filename,
        String contentType,
        long sizeBytes,
        Instant uploadedAt) {

    public enum Source {
        UPLOADED,
        APPLICATION
    }

    public enum ExpiryState {
        NO_EXPIRY,
        VALID,
        /** Expires within {@code TechnicianDocumentService.EXPIRING_DAYS}. */
        EXPIRING,
        EXPIRED
    }
}
