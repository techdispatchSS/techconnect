package silver.solutions.techconnect.dto.response.technician;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import silver.solutions.techconnect.entity.TechnicianAlert;
import silver.solutions.techconnect.entity.TechnicianAlertType;

/** A technician's recent alerts, newest first, and how many they have not read (#93). */
public record TechnicianAlertsResponse(long unread, List<Alert> alerts) {

    public record Alert(
            UUID id,
            TechnicianAlertType type,
            String title,
            String body,
            UUID jobId,
            UUID documentId,
            Instant createdAt,
            boolean read) {

        public static Alert of(TechnicianAlert alert) {
            return new Alert(alert.getId(), alert.getType(), alert.getTitle(), alert.getBody(),
                    alert.getJobId(), alert.getDocumentId(), alert.getCreatedAt(), alert.getReadAt() != null);
        }
    }
}
