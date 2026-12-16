package silver.solutions.techconnect.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import silver.solutions.techconnect.entity.TechnicianDocument;

public interface TechnicianDocumentRepository extends JpaRepository<TechnicianDocument, UUID> {

    List<TechnicianDocument> findByTechnicianIdOrderByCreatedAtDesc(UUID technicianId);

    long countByTechnicianIdAndReplacedAtIsNull(UUID technicianId);

    long countByTechnicianIdAndCreatedAtAfter(UUID technicianId, Instant since);

    /** Application documents this technician has uploaded a renewal of. */
    @Query("""
            select d.replacesApplicationDocumentId from TechnicianDocument d
            where d.technicianId = :technicianId and d.replacesApplicationDocumentId is not null
            """)
    List<UUID> replacedApplicationDocuments(@Param("technicianId") UUID technicianId);

    /** Current documents with an expiry on or before {@code until}, soonest (or longest expired) first. */
    @Query("""
            select d from TechnicianDocument d
            where d.replacedAt is null and d.expiresOn is not null and d.expiresOn <= :until
            order by d.expiresOn asc
            """)
    List<TechnicianDocument> currentExpiringBy(@Param("until") LocalDate until);

    @Query("""
            select d from TechnicianDocument d
            where d.replacedAt is null and d.expiresOn is not null and d.expiresOn <= :until
              and d.technicianId in :technicianIds
            """)
    List<TechnicianDocument> currentExpiringBy(
            @Param("until") LocalDate until, @Param("technicianIds") Collection<UUID> technicianIds);

    /**
     * Claims the 30-day reminder for one document: true for exactly one caller, however many
     * instances run the sweep at once.
     */
    @Modifying
    @Query("update TechnicianDocument d set d.reminded30At = :now where d.id = :id and d.reminded30At is null")
    int claimThirtyDayReminder(@Param("id") UUID id, @Param("now") Instant now);

    /** Claims the 7-day reminder; also counts as the 30-day one, so that is never sent after it. */
    @Modifying
    @Query("""
            update TechnicianDocument d
            set d.reminded7At = :now, d.reminded30At = coalesce(d.reminded30At, :now)
            where d.id = :id and d.reminded7At is null
            """)
    int claimSevenDayReminder(@Param("id") UUID id, @Param("now") Instant now);
}
