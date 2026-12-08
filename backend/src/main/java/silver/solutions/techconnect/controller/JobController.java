package silver.solutions.techconnect.controller;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import silver.solutions.techconnect.dto.request.controller.CloseJobRequest;
import silver.solutions.techconnect.dto.request.controller.TechnicianNoteRequest;
import silver.solutions.techconnect.dto.request.controller.WithdrawJobRequest;
import silver.solutions.techconnect.dto.response.common.PageResponse;
import silver.solutions.techconnect.dto.response.controller.JobCountsResponse;
import silver.solutions.techconnect.dto.response.controller.JobDetailResponse;
import silver.solutions.techconnect.dto.response.controller.JobSummaryResponse;
import silver.solutions.techconnect.security.AuthenticatedUser;
import silver.solutions.techconnect.service.JobProofService;
import silver.solutions.techconnect.service.JobService;

/**
 * The controller's view of jobs in hand (FR-05, FR-07): Active jobs, and Review &amp; close.
 * CONTROLLER-only — enforced centrally by the {@code /v1/controller/**} rule in
 * {@code SecurityConfig}.
 */
@RestController
@RequestMapping("/v1/controller/jobs")
public class JobController {

    private final JobService jobs;
    private final JobProofService proof;

    public JobController(JobService jobs, JobProofService proof) {
        this.jobs = jobs;
        this.proof = proof;
    }

    @GetMapping
    public PageResponse<JobSummaryResponse> list(
            @RequestParam(defaultValue = "ACTIVE") JobService.Stage stage,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return jobs.list(stage, q, page, size);
    }

    @GetMapping("/counts")
    public JobCountsResponse counts() {
        return jobs.counts();
    }

    @GetMapping("/{id}")
    public JobDetailResponse get(@PathVariable UUID id) {
        return jobs.detail(id);
    }

    /** The job's audit trail, oldest first (FR-09). */
    @GetMapping("/{id}/history")
    public List<JobDetailResponse.HistoryEntry> history(@PathVariable UUID id) {
        return jobs.history(id);
    }

    /** A before or after photo from the job card. */
    @GetMapping("/{id}/photos/{photoId}")
    public ResponseEntity<byte[]> photo(@PathVariable UUID id, @PathVariable UUID photoId) {
        return JobImages.response(proof.photo(id, photoId, null));
    }

    /** The customer's finger signature from the job card. */
    @GetMapping("/{id}/signature")
    public ResponseEntity<byte[]> signature(@PathVariable UUID id) {
        return JobImages.response(proof.signature(id, null));
    }

    /** Signs off a submitted job; the incident closes with it. 409 unless it is submitted. */
    @PostMapping("/{id}/close")
    public JobDetailResponse close(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) CloseJobRequest request) {
        jobs.close(id, principal.id(), request == null ? null : request.closingNotes());
        return jobs.detail(id);
    }

    /** Takes a job off its technician before it is reported (#93). 409 once it is reported or closed. */
    @PostMapping("/{id}/withdraw")
    public JobDetailResponse withdraw(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID id,
            @Valid @RequestBody WithdrawJobRequest request) {
        jobs.withdraw(id, principal.id(), request.reason(), request.reassign());
        return jobs.detail(id);
    }

    /** Sends the technician on the job a note (#93). 409 once they are no longer working it. */
    @PostMapping("/{id}/notes")
    public ResponseEntity<Void> sendNote(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID id,
            @Valid @RequestBody TechnicianNoteRequest request) {
        jobs.sendNote(id, principal.id(), request.message());
        return ResponseEntity.noContent().build();
    }
}
