package silver.solutions.techconnect.dto.response.common;

import java.time.LocalDate;
import java.util.UUID;
import silver.solutions.techconnect.entity.DocumentKind;

/**
 * A technician's document that has expired or is about to (#92), for the controller and the
 * manager. Expired ones first, then soonest to expire.
 */
public record ExpiringDocumentResponse(
        UUID documentId,
        UUID technicianId,
        String technicianName,
        DocumentKind kind,
        String title,
        String manufacturer,
        LocalDate expiresOn,
        long daysLeft,
        boolean expired) {
}
