package silver.solutions.techconnect.repository;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import silver.solutions.techconnect.entity.DispatchStatus;
import silver.solutions.techconnect.entity.Incident;
import silver.solutions.techconnect.entity.IncidentStatus;

public interface IncidentRepository
        extends JpaRepository<Incident, UUID>, JpaSpecificationExecutor<Incident> {

    long countByStatus(IncidentStatus status);

    long countByStatusNot(IncidentStatus status);

    /** For reports: what was logged in a window. */
    @Query("""
            select new silver.solutions.techconnect.repository.ReportIncident(i.createdAt, i.closedAt, i.slaDueAt, i.priority)
            from Incident i where i.createdAt >= :from and i.createdAt < :to
            """)
    java.util.List<ReportIncident> reportCreated(@Param("from") Instant from, @Param("to") Instant to);

    /** For reports: what was closed in a window. */
    @Query("""
            select new silver.solutions.techconnect.repository.ReportIncident(i.createdAt, i.closedAt, i.slaDueAt, i.priority)
            from Incident i where i.closedAt >= :from and i.closedAt < :to
            """)
    java.util.List<ReportIncident> reportClosed(@Param("from") Instant from, @Param("to") Instant to);

    /** For the export: everything logged or closed in a window, oldest first. */
    @Query("""
            select i.id from Incident i
            where (i.createdAt >= :from and i.createdAt < :to) or (i.closedAt >= :from and i.closedAt < :to)
            order by i.createdAt, i.id
            """)
    java.util.List<UUID> findIdsLoggedOrClosed(@Param("from") Instant from, @Param("to") Instant to);

    Optional<Incident> findByFreshdeskTicketId(String freshdeskTicketId);

    /** Other incidents at the same address, ignoring case and surrounding spaces (#87). */
    @Query("""
            select i.id from Incident i
            where i.id <> :id and lower(trim(i.siteAddress)) = lower(trim(:address))
            """)
    java.util.List<UUID> findOtherIdsAtAddress(@Param("id") UUID id, @Param("address") String address);

    /**
     * Row-locked read, so two Controllers dispatching the same incident at once (or a dispatch
     * racing the sweep that re-queues an expired one) serialise instead of both passing the
     * "no live dispatch yet" check.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Incident i where i.id = :id")
    Optional<Incident> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Not CLOSED, and with no dispatch still standing — every one lapsed to EXPIRED or was
     * WITHDRAWN from its technician (#93) — i.e. nobody is on it.
     */
    @Query("""
            select count(i) from Incident i
            where i.status <> :closed
              and not exists (
                select 1 from Dispatch d
                where d.incidentId = i.id and d.status <> :expired and d.status <> :withdrawn
              )
            """)
    long countUnassigned(
            @Param("closed") IncidentStatus closed,
            @Param("expired") DispatchStatus expired,
            @Param("withdrawn") DispatchStatus withdrawn);

    /**
     * Past its SLA and still open. Computed from the clock rather than read from the
     * {@code OVERDUE} status, which nothing would ever write: an incident is overdue the moment
     * its SLA passes, whether it is new or already being worked. A row someone has explicitly
     * marked {@code OVERDUE} still counts.
     */
    @Query("""
            select count(i) from Incident i
            where i.status <> :closed
              and (i.status = :overdue or (i.slaDueAt is not null and i.slaDueAt < :now))
            """)
    long countOverdue(
            @Param("closed") IncidentStatus closed,
            @Param("overdue") IncidentStatus overdue,
            @Param("now") Instant now);
}
