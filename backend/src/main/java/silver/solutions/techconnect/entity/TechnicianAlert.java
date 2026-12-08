package silver.solutions.techconnect.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Something a technician was told, for the in-app list of alerts and its unread count (#93). */
@Entity
@Table(name = "technician_alerts")
@Getter
@Setter
@NoArgsConstructor
public class TechnicianAlert {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "technician_id", nullable = false, updatable = false)
    private UUID technicianId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private TechnicianAlertType type;

    @Column(nullable = false, updatable = false)
    private String title;

    @Column(updatable = false)
    private String body;

    /** The job it is about, if any: tapping the alert opens it. */
    @Column(name = "job_id", updatable = false)
    private UUID jobId;

    /** The document it is about, for expiry reminders. */
    @Column(name = "document_id", updatable = false)
    private UUID documentId;

    /** The controller who sent it, for a note; null when the system raised it. */
    @Column(name = "sent_by", updatable = false)
    private UUID sentBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "read_at")
    private Instant readAt;
}
