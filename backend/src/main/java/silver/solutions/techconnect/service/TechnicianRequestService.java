package silver.solutions.techconnect.service;

import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import silver.solutions.techconnect.exception.ApiException;
import silver.solutions.techconnect.repository.JobRepository;

/**
 * Makes a technician's action safe to send twice (#88). The app gives each action it may have to
 * retry, such as one saved while offline, a key in the {@code Idempotency-Key} header. The first
 * request with a key does the action; a repeat does nothing and the caller answers with the job as
 * it now stands. The key is recorded in the same transaction as the action, so an action that
 * fails leaves no key behind and can be tried again.
 */
@Service
public class TechnicianRequestService {

    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{8,64}");

    private final JdbcTemplate jdbc;
    private final JobRepository jobs;

    public TechnicianRequestService(JdbcTemplate jdbc, JobRepository jobs) {
        this.jdbc = jdbc;
        this.jobs = jobs;
    }

    /** Runs {@code action} unless this key was already used by this technician. */
    @Transactional
    public void once(UUID technicianId, UUID jobId, String key, Runnable action) {
        if (key == null || key.isBlank()) {
            action.run();
            return;
        }
        if (!KEY.matcher(key).matches()) {
            throw ApiException.badRequest("Idempotency-Key must be 8 to 64 letters, digits, - or _.");
        }
        if (!jobs.existsById(jobId)) {
            throw ApiException.notFound("Job not found");
        }
        // A concurrent request with the same key waits here for the first to finish, then skips.
        int inserted = jdbc.update("""
                INSERT INTO technician_requests (idempotency_key, technician_id, job_id)
                VALUES (?, ?, ?)
                ON CONFLICT DO NOTHING
                """, key, technicianId, jobId);
        if (inserted == 1) {
            action.run();
        }
    }
}
