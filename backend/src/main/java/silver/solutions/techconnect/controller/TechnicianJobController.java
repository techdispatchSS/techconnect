package silver.solutions.techconnect.controller;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import silver.solutions.techconnect.dto.request.controller.JobReportRequest;
import silver.solutions.techconnect.dto.request.technician.UpdateJobStatusRequest;
import silver.solutions.techconnect.dto.response.common.PageResponse;
import silver.solutions.techconnect.dto.response.controller.JobSummaryResponse;
import silver.solutions.techconnect.dto.response.technician.MyJobResponse;
import silver.solutions.techconnect.entity.PhotoPhase;
import silver.solutions.techconnect.security.AuthenticatedUser;
import silver.solutions.techconnect.service.JobProofService;
import silver.solutions.techconnect.service.JobService;
import silver.solutions.techconnect.service.TechnicianJobViewService;
import silver.solutions.techconnect.service.TechnicianRequestService;

/**
 * A technician's own jobs and moving them along (FR-06, PRD §8.4). TECHNICIAN-only — enforced
 * centrally by the {@code /v1/technician/**} rule in {@code SecurityConfig}. Someone else's job
 * is a 404, the same as one that does not exist.
 */
@RestController
@RequestMapping("/v1/technician/jobs")
public class TechnicianJobController {

    /** Sent by the app with an action it may retry (#88); a repeat of one already done is a no-op. */
    static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final JobService jobs;
    private final JobProofService proof;
    private final TechnicianJobViewService views;
    private final TechnicianRequestService requests;

    public TechnicianJobController(
            JobService jobs,
            JobProofService proof,
            TechnicianJobViewService views,
            TechnicianRequestService requests) {
        this.jobs = jobs;
        this.proof = proof;
        this.views = views;
        this.requests = requests;
    }

    /** Everything in hand, then the most recent finished ones. */
    @GetMapping
    public List<JobSummaryResponse> list(@AuthenticationPrincipal AuthenticatedUser principal) {
        return jobs.forTechnician(principal.id());
    }

    /** Finished jobs (submitted or closed), newest first, a page at a time. */
    @GetMapping("/past")
    public PageResponse<JobSummaryResponse> past(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return jobs.pastFor(principal.id(), page, size);
    }

    @GetMapping("/{id}")
    public MyJobResponse get(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID id) {
        return mine(id, principal.id());
    }

    /**
     * One step on. Timestamps are the server's, except for a step the app saved offline and sends
     * late, dated within bounds (#88). 409 for a step that isn't allowed from where the job is;
     * 400 for a hold without a reason.
     */
    @PutMapping("/{id}/status")
    public MyJobResponse updateStatus(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID id,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String key,
            @Valid @RequestBody UpdateJobStatusRequest request) {
        requests.once(principal.id(), id, key, () -> jobs.advance(id, principal.id(), request.status(),
                request.reason(), request.latitude(), request.longitude(), request.occurredAt()));
        return mine(id, principal.id());
    }

    /**
     * The job card, once the work is complete (FR-06). This locks the job: from here it is the
     * controller's to review, so another submit or status change is a 409.
     */
    @PostMapping("/{id}/submit")
    public MyJobResponse submit(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID id,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String key,
            @Valid @RequestBody JobReportRequest report) {
        requests.once(principal.id(), id, key, () -> jobs.submitReport(id, principal.id(), report));
        return mine(id, principal.id());
    }

    /**
     * A before or after photo for the job card. Before photos once on site; after photos once the
     * work is complete; up to {@value JobProofService#MAX_PER_PHASE} of each.
     */
    @PostMapping(path = "/{id}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public MyJobResponse addPhoto(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID id,
            @RequestParam PhotoPhase phase,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String key,
            @RequestPart("file") MultipartFile file) {
        requests.once(principal.id(), id, key, () -> proof.addPhoto(id, principal.id(), phase, file));
        return mine(id, principal.id());
    }

    /** Until the card is submitted. */
    @DeleteMapping("/{id}/photos/{photoId}")
    public MyJobResponse removePhoto(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID id,
            @PathVariable UUID photoId) {
        proof.removePhoto(id, principal.id(), photoId);
        return mine(id, principal.id());
    }

    @GetMapping("/{id}/photos/{photoId}")
    public ResponseEntity<byte[]> photo(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID id,
            @PathVariable UUID photoId) {
        return JobImages.response(proof.photo(id, photoId, principal.id()));
    }

    /**
     * The files on the job's Freshdesk ticket (#87), with Freshdesk's own short-lived links. Empty
     * for an incident logged by hand; 503 if Freshdesk can't be reached.
     */
    @GetMapping("/{id}/ticket-files")
    public List<MyJobResponse.TicketFile> ticketFiles(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID id) {
        return views.ticketFiles(id, principal.id());
    }

    @GetMapping("/{id}/signature")
    public ResponseEntity<byte[]> signature(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID id) {
        return JobImages.response(proof.signature(id, principal.id()));
    }

    private MyJobResponse mine(UUID jobId, UUID technicianId) {
        return views.view(jobId, technicianId);
    }
}
