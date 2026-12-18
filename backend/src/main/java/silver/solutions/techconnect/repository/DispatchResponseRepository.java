package silver.solutions.techconnect.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import silver.solutions.techconnect.entity.DispatchResponse;
import silver.solutions.techconnect.entity.DispatchResponseStatus;

public interface DispatchResponseRepository extends JpaRepository<DispatchResponse, UUID> {

    List<DispatchResponse> findByDispatchId(UUID dispatchId);

    List<DispatchResponse> findByDispatchIdIn(Collection<UUID> dispatchIds);

    Optional<DispatchResponse> findByDispatchIdAndTechnicianId(UUID dispatchId, UUID technicianId);

    /** Rows of (technicianId, response, count) for offers made since {@code since} that are no longer pending. */
    @Query("""
            select r.technicianId, r.response, count(r) from DispatchResponse r
            where r.technicianId in :technicianIds and r.createdAt >= :since and r.response <> :pending
            group by r.technicianId, r.response
            """)
    List<Object[]> countSettledSince(
            @Param("technicianIds") Collection<UUID> technicianIds,
            @Param("since") Instant since,
            @Param("pending") DispatchResponseStatus pending);

    /** For reports: every answer to the dispatches sent in a window. */
    @Query("""
            select new silver.solutions.techconnect.repository.ReportAnswer(r.technicianId, r.response, r.respondedAt, d.createdAt)
            from DispatchResponse r, Dispatch d
            where d.id = r.dispatchId and d.createdAt >= :from and d.createdAt < :to
            """)
    List<ReportAnswer> reportAnswers(@Param("from") Instant from, @Param("to") Instant to);

    /** The same, for one technician. */
    @Query("""
            select new silver.solutions.techconnect.repository.ReportAnswer(r.technicianId, r.response, r.respondedAt, d.createdAt)
            from DispatchResponse r, Dispatch d
            where d.id = r.dispatchId and d.createdAt >= :from and d.createdAt < :to
              and r.technicianId = :technicianId
            """)
    List<ReportAnswer> reportAnswersOf(
            @Param("technicianId") UUID technicianId, @Param("from") Instant from, @Param("to") Instant to);
}
