package silver.solutions.techconnect.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import silver.solutions.techconnect.entity.Job;

/** Where a job's photos and signature land in the bucket. */
class JobEvidenceKeyTest {

    private static final UUID JOB = UUID.fromString("fb3a368e-6f12-4664-930e-52b7a20fdd86");

    private static Job acceptedAt(String instant) {
        Job job = new Job();
        job.setId(JOB);
        job.setCreatedAt(Instant.parse(instant));
        return job;
    }

    @Test
    void filesSitInTheJobsFolderUnderTheMonthItWasAccepted() {
        String key = JobProofService.evidenceKey(acceptedAt("2026-12-04T17:51:00Z"), "before", "jpg");

        assertThat(key).matches("jobs/2026/12/" + JOB + "/before-[0-9a-f-]{36}[.]jpg");
    }

    @Test
    void theMonthIsTakenInUtcSoAJobNeverSplitsAcrossFolders() {
        Job job = acceptedAt("2026-11-30T23:30:00Z");

        assertThat(JobProofService.evidenceKey(job, "after", "jpg")).startsWith("jobs/2026/11/" + JOB + "/after-");
        assertThat(JobProofService.evidenceKey(job, "signature", "png"))
                .startsWith("jobs/2026/11/" + JOB + "/signature-")
                .endsWith(".png");
    }

    @Test
    void twoPhotosOfTheSameKindNeverShareAKey() {
        Job job = acceptedAt("2026-12-04T08:00:00Z");

        assertThat(JobProofService.evidenceKey(job, "before", "jpg"))
                .isNotEqualTo(JobProofService.evidenceKey(job, "before", "jpg"));
    }
}
