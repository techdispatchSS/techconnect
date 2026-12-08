package silver.solutions.techconnect.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import silver.solutions.techconnect.entity.TechnicianAlert;

public interface TechnicianAlertRepository extends JpaRepository<TechnicianAlert, UUID> {

    List<TechnicianAlert> findByTechnicianIdOrderByCreatedAtDesc(UUID technicianId, Pageable page);

    long countByTechnicianIdAndReadAtIsNull(UUID technicianId);

    @Modifying
    @Query("""
            update TechnicianAlert a set a.readAt = :now
            where a.technicianId = :technicianId and a.readAt is null
            """)
    int markAllRead(@Param("technicianId") UUID technicianId, @Param("now") Instant now);

    @Modifying
    @Query("""
            update TechnicianAlert a set a.readAt = :now
            where a.id = :id and a.technicianId = :technicianId and a.readAt is null
            """)
    int markRead(@Param("id") UUID id, @Param("technicianId") UUID technicianId, @Param("now") Instant now);
}
