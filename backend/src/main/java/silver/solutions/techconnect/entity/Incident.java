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
 * A logged fault (PRD FR-02, FR-03) — sourced from Freshdesk or logged directly by a
 * Controller when a client calls in. This is the queue the controller dashboard works from.
 */
@Entity
@Table(name = "incidents")
@Getter
@Setter
@NoArgsConstructor
public class Incident {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "freshdesk_ticket_id")
    private String freshdeskTicketId;

    @Column(name = "client_name", nullable = false)
    private String clientName;

    @Column(name = "site_address")
    private String siteAddress;

    @Column(name = "site_latitude")
    private BigDecimal siteLatitude;

    @Column(name = "site_longitude")
    private BigDecimal siteLongitude;

    @Column(name = "contact_name")
    private String contactName;

    @Column(name = "contact_phone")
    private String contactPhone;

    @Column(name = "issue_type")
    private String issueType;

    @Enumerated(EnumType.STRING)
    private IncidentPriority priority;

    private String sla;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private IncidentStatus status = IncidentStatus.NEW;

    private String description;

    @Column(name = "infrastructure_type")
    private String infrastructureType;

    @Column(name = "inventory_notes")
    private String inventoryNotes;

    @Column(name = "additional_notes")
    private String additionalNotes;

    /** How to get in on site: gate codes, keys, parking. Shown to the technician on the job. */
    @Column(name = "access_notes")
    private String accessNotes;

    /**
     * A visit asked for another one (#90): which job, why, and when. Cleared once a follow-up is
     * dispatched; until then the queue flags the incident.
     */
    @Column(name = "return_visit_job_id")
    private UUID returnVisitJobId;

    @Enumerated(EnumType.STRING)
    @Column(name = "return_visit_reason")
    private ReturnVisitReason returnVisitReason;

    @Column(name = "return_visit_notes")
    private String returnVisitNotes;

    @Column(name = "return_visit_requested_at")
    private Instant returnVisitRequestedAt;

    @Column(name = "sla_due_at")
    private Instant slaDueAt;

    /** When it was closed, from the job being closed out here or the ticket resolving in Freshdesk. */
    @Column(name = "closed_at")
    private Instant closedAt;

    /** The controller currently dispatching this incident; only meaningful until lockExpiresAt. */
    @Column(name = "locked_by")
    private UUID lockedBy;

    @Column(name = "lock_expires_at")
    private Instant lockExpiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    /** Who holds the dispatch lock right now, or null if nobody does or it has lapsed. */
    public UUID liveLockHolder(Instant now) {
        return lockedBy != null && lockExpiresAt != null && lockExpiresAt.isAfter(now)
                ? lockedBy
                : null;
    }

    /**
     * Derived from the clock, not stored: the SLA passing is what makes an incident overdue,
     * regardless of whether it is new, being dispatched or in hand. Kept in step with the
     * "Overdue" queue filter and KPI (see {@code IncidentSpecifications}).
     */
    public boolean isOverdue() {
        if (status == IncidentStatus.CLOSED) {
            return false;
        }
        return status == IncidentStatus.OVERDUE
                || (slaDueAt != null && slaDueAt.isBefore(Instant.now()));
    }
}
