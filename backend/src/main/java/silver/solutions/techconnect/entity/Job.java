package silver.solutions.techconnect.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A technician's on-site work against an accepted {@link Dispatch} (PRD FR-05, FR-06, FR-07).
 * {@code dispatchId} is nullable — a job can in principle exist without one (e.g. work assigned
 * outside the dispatch flow) even though every current write path always sets it.
 *
 * <p>Like every other entity here, related rows ({@code incidentId}, {@code dispatchId},
 * {@code technicianId}, {@code closedBy}) are plain UUID foreign keys rather than
 * {@code @ManyToOne} associations — consistent with {@link Dispatch#getIncidentId()}.
 */
@Entity
@Table(name = "jobs")
@Getter
@Setter
@NoArgsConstructor
public class Job {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "incident_id", nullable = false)
    private UUID incidentId;

    @Column(name = "dispatch_id")
    private UUID dispatchId;

    @Column(name = "technician_id", nullable = false)
    private UUID technicianId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private JobStatus status = JobStatus.EN_ROUTE;

    // FR-06: recorded automatically as the technician moves through the job, not entered by
    // hand — these three are set by the service layer as each status transition happens.
    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "arrived_at")
    private Instant arrivedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "resolution_notes")
    private String resolutionNotes;

    @Column(name = "root_cause")
    private String rootCause;

    private String recommendations;

    @Column(name = "labour_hours")
    private BigDecimal labourHours;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "closed_by")
    private UUID closedBy;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "closing_notes")
    private String closingNotes;

    // --- customer sign-off (captured on the technician's phone at submission) ----------------

    @Column(name = "signoff_customer_name")
    private String signOffCustomerName;

    /** Private storage key of the signature PNG; never handed out, only streamed. */
    @Column(name = "signoff_signature_key")
    private String signOffSignatureKey;

    /** The server's time at submission, never the phone's. */
    @Column(name = "signoff_signed_at")
    private Instant signOffSignedAt;

    /** Why no customer signed. Set instead of a name and signature, never with them. */
    @Column(name = "signoff_waived_reason")
    private String signOffWaivedReason;

    // --- travel and time on site -------------------------------------------------------------

    @Column(name = "start_latitude")
    private BigDecimal startLatitude;

    @Column(name = "start_longitude")
    private BigDecimal startLongitude;

    @Column(name = "arrival_latitude")
    private BigDecimal arrivalLatitude;

    @Column(name = "arrival_longitude")
    private BigDecimal arrivalLongitude;

    @Column(name = "travel_distance_km")
    private BigDecimal travelDistanceKm;

    @Enumerated(EnumType.STRING)
    @Column(name = "travel_distance_source")
    private DistanceSource travelDistanceSource;

    /** The routing service's driving-time estimate; null for a straight-line distance. */
    @Column(name = "route_drive_minutes")
    private Integer routeDriveMinutes;

    /** Accepted to arrived. */
    @Column(name = "travel_minutes")
    private Integer travelMinutes;

    /** Total time on hold so far. */
    @Column(name = "on_hold_minutes", nullable = false)
    private int onHoldMinutes;

    /** Arrived to complete, less time on hold. */
    @Column(name = "on_site_minutes")
    private Integer onSiteMinutes;

    /** Set when the visit could not finish the work and someone has to go back (#90). */
    @Enumerated(EnumType.STRING)
    @Column(name = "return_visit_reason")
    private ReturnVisitReason returnVisitReason;

    @Column(name = "return_visit_notes")
    private String returnVisitNotes;

    /** When a controller took the job off its technician (#93), and who. */
    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancelled_by")
    private UUID cancelledBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }
}
