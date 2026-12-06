package silver.solutions.techconnect.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import silver.solutions.techconnect.entity.JobPhoto;
import silver.solutions.techconnect.entity.PhotoPhase;

public interface JobPhotoRepository extends JpaRepository<JobPhoto, UUID> {

    List<JobPhoto> findByJobIdOrderByCreatedAtAsc(UUID jobId);

    long countByJobIdAndPhase(UUID jobId, PhotoPhase phase);

    /** How many photos each of these jobs has, as (job id, count) pairs; jobs with none are left out. */
    @Query("select p.jobId, count(p) from JobPhoto p where p.jobId in :jobIds group by p.jobId")
    List<Object[]> countByJobIds(@Param("jobIds") Collection<UUID> jobIds);
}
