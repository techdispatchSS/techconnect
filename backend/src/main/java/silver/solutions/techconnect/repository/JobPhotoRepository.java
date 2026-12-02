package silver.solutions.techconnect.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import silver.solutions.techconnect.entity.JobPhoto;
import silver.solutions.techconnect.entity.PhotoPhase;

public interface JobPhotoRepository extends JpaRepository<JobPhoto, UUID> {

    List<JobPhoto> findByJobIdOrderByCreatedAtAsc(UUID jobId);

    long countByJobIdAndPhase(UUID jobId, PhotoPhase phase);
}
