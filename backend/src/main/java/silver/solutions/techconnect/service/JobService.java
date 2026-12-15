package silver.solutions.techconnect.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import silver.solutions.techconnect.dto.request.controller.JobReportRequest;
import silver.solutions.techconnect.dto.response.common.PageResponse;
import silver.solutions.techconnect.dto.response.controller.JobCountsResponse;
import silver.solutions.techconnect.dto.response.controller.JobDetailResponse;
import silver.solutions.techconnect.dto.response.controller.JobSummaryResponse;
import silver.solutions.techconnect.entity.Dispatch;
import silver.solutions.techconnect.entity.DispatchStatus;
import silver.solutions.techconnect.entity.Incident;
import silver.solutions.techconnect.entity.IncidentEventType;
import silver.solutions.techconnect.entity.IncidentStatus;
import silver.solutions.techconnect.entity.Job;
import silver.solutions.techconnect.entity.JobStatus;
import silver.solutions.techconnect.entity.JobPhoto;
import silver.solutions.techconnect.entity.JobStatusHistory;
import silver.solutions.techconnect.entity.PartUsed;
import silver.solutions.techconnect.entity.PhotoPhase;
import silver.solutions.techconnect.entity.TechnicianAlertType;
import silver.solutions.techconnect.entity.TechnicianProfile;
import silver.solutions.techconnect.entity.TechnicianStatus;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.exception.ApiException;
import silver.solutions.techconnect.integration.freshdesk.FreshdeskUpdateService;
import silver.solutions.techconnect.integration.routes.RouteEstimator;
import silver.solutions.techconnect.mapper.IncidentMapper;
import silver.solutions.techconnect.repository.DispatchRepository;
import silver.solutions.techconnect.repository.IncidentRepository;
import silver.solutions.techconnect.repository.JobPhotoRepository;
import silver.solutions.techconnect.repository.JobRepository;
import silver.solutions.techconnect.repository.JobStatusHistoryRepository;
import silver.solutions.techconnect.repository.PartUsedRepository;
import silver.solutions.techconnect.repository.TechnicianProfileRepository;
import silver.solutions.techconnect.repository.UserRepository;
import silver.solutions.techconnect.util.Strings;

/**
 * A job's life from the moment a technician accepts a dispatch to the controller closing it
 * out (PRD FR-05, FR-06, FR-07).
 *
 * <p>The state machine lives here, not in the screens: a technician moves a job through
 * en route, on site, work started, on hold, resumed and complete; submits a report; and the
 * controller reviews and closes it. Each step is recorded in {@code job_status_history} with
 * who made it, so the trail the controller sees is the same one FR-09 asks to keep.
 *
 * <p>Nothing here knows whether the technician is a person on the technician app or the demo
 * strip: both call {@link #advance} and {@link #submitReport}, so what the controller sees in
 * a demo is what a real job would produce.
 */
@Service
public class JobService {

    private static final Logger log = LoggerFactory.getLogger(JobService.class);

    /** A tab on the controller's job screens. */
    public enum Stage {
        /** Accepted, and the technician is on the way, on site, or finishing up. */
        ACTIVE(EnumSet.of(
                JobStatus.EN_ROUTE, JobStatus.ON_SITE, JobStatus.WORK_STARTED,
                JobStatus.ON_HOLD, JobStatus.WORK_RESUMED, JobStatus.COMPLETE)),
        /** Report submitted; waiting for the controller to review and close it. */
        REVIEW(EnumSet.of(JobStatus.SUBMITTED)),
        /** Closed after review, or taken off the technician before it was finished (#93). */
        CLOSED(EnumSet.of(JobStatus.CLOSED, JobStatus.CANCELLED));

        private final Set<JobStatus> statuses;

        Stage(Set<JobStatus> statuses) {
            this.statuses = statuses;
        }

        public Set<JobStatus> statuses() {
            return statuses;
        }
    }

    /** Where a technician can move a job from each status. SUBMITTED and CLOSED have their own steps. */
    private static final Map<JobStatus, Set<JobStatus>> NEXT = new EnumMap<>(JobStatus.class);

    static {
        NEXT.put(JobStatus.EN_ROUTE, EnumSet.of(JobStatus.ON_SITE));
        NEXT.put(JobStatus.ON_SITE, EnumSet.of(JobStatus.WORK_STARTED));
        NEXT.put(JobStatus.WORK_STARTED, EnumSet.of(JobStatus.ON_HOLD, JobStatus.COMPLETE));
        NEXT.put(JobStatus.ON_HOLD, EnumSet.of(JobStatus.WORK_RESUMED));
        NEXT.put(JobStatus.WORK_RESUMED, EnumSet.of(JobStatus.ON_HOLD, JobStatus.COMPLETE));
        NEXT.put(JobStatus.COMPLETE, EnumSet.noneOf(JobStatus.class));
    }

    /** Statuses in which the technician is committed to this job (and so not free for another). */
    static final Set<JobStatus> TECHNICIAN_OCCUPIED = EnumSet.of(
            JobStatus.EN_ROUTE, JobStatus.ON_SITE, JobStatus.WORK_STARTED,
            JobStatus.ON_HOLD, JobStatus.WORK_RESUMED);

    private final JobRepository jobs;
    private final JobStatusHistoryRepository history;
    private final PartUsedRepository parts;
    private final IncidentRepository incidents;
    private final DispatchRepository dispatches;
    private final UserRepository users;
    private final TechnicianProfileRepository profiles;
    private final FreshdeskUpdateService freshdesk;
    private final IncidentEventService events;
    private final RealtimeEvents realtime;
    private final JobPhotoRepository photos;
    private final JobProofService proof;
    private final RouteEstimator routes;
    private final TechnicianAlertService alerts;

    /** A position older than this at accept is not where the technician set off from. */
    static final Duration FRESH_LOCATION = Duration.ofMinutes(30);

    public JobService(
            JobRepository jobs,
            JobStatusHistoryRepository history,
            PartUsedRepository parts,
            IncidentRepository incidents,
            DispatchRepository dispatches,
            UserRepository users,
            TechnicianProfileRepository profiles,
            FreshdeskUpdateService freshdesk,
            IncidentEventService events,
            RealtimeEvents realtime,
            JobPhotoRepository photos,
            JobProofService proof,
            RouteEstimator routes,
            TechnicianAlertService alerts) {
        this.jobs = jobs;
        this.history = history;
        this.parts = parts;
        this.incidents = incidents;
        this.dispatches = dispatches;
        this.users = users;
        this.profiles = profiles;
        this.freshdesk = freshdesk;
        this.events = events;
        this.realtime = realtime;
        this.photos = photos;
        this.proof = proof;
        this.routes = routes;
        this.alerts = alerts;
    }

    // --- writes -------------------------------------------------------------------------------

    /**
     * Opens the job for a dispatch that has just been accepted. Runs in the accept's own
     * transaction, so a dispatch is never accepted without a job to follow. A retried accept
     * finds the job already there and changes nothing.
     */
    @Transactional
    public Job openFor(Dispatch dispatch, UUID technicianId) {
        Job existing = jobs.findByDispatchId(dispatch.getId()).orElse(null);
        if (existing != null) {
            return existing;
        }

        Job job = new Job();
        job.setIncidentId(dispatch.getIncidentId());
        job.setDispatchId(dispatch.getId());
        job.setTechnicianId(technicianId);
        job.setStatus(JobStatus.EN_ROUTE);
        // Where they set off from: their last reported position, if it is recent enough to be it.
        profiles.findById(technicianId)
                .filter(p -> p.getLastLatitude() != null && p.getLastLocationAt() != null
                        && p.getLastLocationAt().isAfter(Instant.now().minus(FRESH_LOCATION)))
                .ifPresent(p -> {
                    job.setStartLatitude(p.getLastLatitude());
                    job.setStartLongitude(p.getLastLongitude());
                });
        Job saved = jobs.save(job);
        record(saved, null, JobStatus.EN_ROUTE, "Dispatch accepted", technicianId);

        // The technician is spoken for. Left alone if they had already set themselves offline.
        profiles.findById(technicianId)
                .filter(p -> p.getStatus() == TechnicianStatus.AVAILABLE)
                .ifPresent(p -> {
                    p.setStatus(TechnicianStatus.ON_JOB);
                    profiles.save(p);
                });
        log.info("Job {} opened for dispatch {} (technician {})", saved.getId(), dispatch.getId(), technicianId);
        return saved;
    }

    /**
     * Moves a job one step along, as the technician who holds it. The step must be a legal one
     * from where the job is; putting a job on hold needs a reason, which the controller sees.
     */
    @Transactional
    public Job advance(UUID jobId, UUID technicianId, JobStatus to, String reason) {
        return advance(jobId, technicianId, to, reason, null, null);
    }

    /**
     * As {@link #advance(UUID, UUID, JobStatus, String)}, with the phone's position if it gave
     * one. On arrival that position, and where they set off from, give the travel distance.
     */
    @Transactional
    public Job advance(
            UUID jobId, UUID technicianId, JobStatus to, String reason, Double latitude, Double longitude) {
        return advance(jobId, technicianId, to, reason, latitude, longitude, null);
    }

    /**
     * How far back a step saved offline may be dated (#88). Older than this, or before the job's
     * last change, and it is dated at the earliest moment that still makes sense.
     */
    static final Duration OFFLINE_GRACE = Duration.ofHours(24);

    public Job advance(
            UUID jobId, UUID technicianId, JobStatus to, String reason, Double latitude, Double longitude,
            Instant occurredAt) {
        Job job = lock(jobId);
        requireHolder(job, technicianId);

        Set<JobStatus> allowed = NEXT.getOrDefault(job.getStatus(), Set.of());
        if (!allowed.contains(to)) {
            throw ApiException.conflict(
                    "A job that is " + label(job.getStatus()) + " cannot move to " + label(to) + ".");
        }
        String note = Strings.blankToNull(Strings.cleanText(reason));
        if (to == JobStatus.ON_HOLD && note == null) {
            throw ApiException.badRequest("Say why the job is being put on hold.");
        }

        Instant now = actedAt(job, occurredAt);
        switch (to) {
            case ON_SITE -> arrive(job, now, latitude, longitude);
            case WORK_STARTED -> job.setStartedAt(now);
            case WORK_RESUMED -> job.setOnHoldMinutes(job.getOnHoldMinutes() + minutesOnHold(job, now));
            case COMPLETE -> {
                job.setCompletedAt(now);
                job.setOnSiteMinutes(Math.max(0,
                        minutesBetween(job.getArrivedAt(), now) - job.getOnHoldMinutes()));
            }
            default -> { }
        }
        JobStatus from = job.getStatus();
        job.setStatus(to);
        jobs.save(job);
        record(job, from, to, note, technicianId, now);

        switch (to) {
            case ON_HOLD -> setIncidentStatus(job.getIncidentId(), IncidentStatus.ON_HOLD);
            case WORK_RESUMED -> setIncidentStatus(job.getIncidentId(), IncidentStatus.IN_PROGRESS);
            case COMPLETE -> freeTechnician(job);
            default -> { }
        }
        return job;
    }

    /**
     * The technician's report on finished work, from the technician app: it must carry the before
     * and after photos and the customer's sign-off. Only a completed job can be submitted.
     */
    @Transactional
    public Job submitReport(UUID jobId, UUID technicianId, JobReportRequest report) {
        return submitReport(jobId, technicianId, report, true);
    }

    /**
     * {@code requireProof} false is the demo strip, which has no phone to take photos or a
     * customer to sign; its report shows as having no sign-off.
     */
    @Transactional
    public Job submitReport(UUID jobId, UUID technicianId, JobReportRequest report, boolean requireProof) {
        Job job = lock(jobId);
        requireHolder(job, technicianId);
        if (job.getStatus() != JobStatus.COMPLETE) {
            throw ApiException.conflict("Only a completed job can be submitted. This one is "
                    + label(job.getStatus()) + ".");
        }

        job.setResolutionNotes(Strings.blankToNull(Strings.cleanText(report.resolutionNotes())));
        job.setRootCause(Strings.blankToNull(Strings.cleanText(report.rootCause())));
        job.setRecommendations(Strings.blankToNull(Strings.cleanText(report.recommendations())));
        job.setLabourHours(report.labourHours());
        JobReportRequest.ReturnVisit returnVisit = report.returnVisit();
        String returnNotes = null;
        if (returnVisit != null) {
            returnNotes = Strings.blankToNull(Strings.cleanText(returnVisit.notes()));
            if (returnNotes == null) {
                throw ApiException.badRequest("Say what the return visit needs.");
            }
            job.setReturnVisitReason(returnVisit.reason());
            job.setReturnVisitNotes(returnNotes);
        }

        String signatureKey = null;
        if (requireProof) {
            proof.requirePhotos(jobId);
            signatureKey = signOff(job, report.signOff());
        }
        try {
            job.setSubmittedAt(Instant.now());
            job.setStatus(JobStatus.SUBMITTED);
            jobs.save(job);
        } catch (RuntimeException e) {
            if (signatureKey != null) {
                proof.discardSignature(signatureKey);
            }
            throw e;
        }

        if (report.parts() != null) {
            for (JobReportRequest.Part part : report.parts()) {
                PartUsed used = new PartUsed();
                used.setJobId(job.getId());
                used.setPartName(Strings.cleanText(part.name()));
                used.setQuantity(part.quantity());
                used.setSerialNumber(Strings.blankToNull(Strings.cleanText(part.serialNumber())));
                used.setPartNumber(Strings.blankToNull(Strings.cleanText(part.partNumber())));
                parts.save(used);
            }
        }
        if (returnVisit != null) {
            requestReturnVisit(job, returnNotes, technicianId);
        }
        record(job, JobStatus.COMPLETE, JobStatus.SUBMITTED, null, technicianId);
        return job;
    }

    /**
     * Flags the incident for another visit (#90): the queue shows it until a follow-up is
     * dispatched, and the incident stays open when this visit is closed.
     */
    private void requestReturnVisit(Job job, String notes, UUID technicianId) {
        incidents.findByIdForUpdate(job.getIncidentId()).ifPresent(incident -> {
            incident.setReturnVisitJobId(job.getId());
            incident.setReturnVisitReason(job.getReturnVisitReason());
            incident.setReturnVisitNotes(notes);
            incident.setReturnVisitRequestedAt(Instant.now());
            incidents.save(incident);
            events.record(incident.getId(), IncidentEventType.RETURN_VISIT_REQUESTED, technicianId,
                    job.getDispatchId(),
                    Strings.truncate("Return visit needed (" + job.getReturnVisitReason().label().toLowerCase()
                            + "): " + notes, 500));
        });
    }

    /**
     * The controller's sign-off: the job and its incident are closed. A visit that asked for a
     * return visit closes on its own, and the incident stays open for the next one.
     */
    @Transactional
    public Job close(UUID jobId, UUID controllerId, String closingNotes) {
        Job job = lock(jobId);
        if (job.getStatus() != JobStatus.SUBMITTED) {
            throw ApiException.conflict(job.getStatus() == JobStatus.CLOSED
                    ? "This job is already closed."
                    : "Only a submitted job can be closed. This one is " + label(job.getStatus()) + ".");
        }
        Instant now = Instant.now();
        job.setStatus(JobStatus.CLOSED);
        job.setClosedBy(controllerId);
        job.setClosedAt(now);
        job.setClosingNotes(Strings.blankToNull(Strings.cleanText(closingNotes)));
        jobs.save(job);
        record(job, JobStatus.SUBMITTED, JobStatus.CLOSED, job.getClosingNotes(), controllerId);

        if (job.getReturnVisitReason() != null) {
            return job;
        }
        incidents.findByIdForUpdate(job.getIncidentId()).ifPresent(incident -> {
            if (incident.getStatus() != IncidentStatus.CLOSED) {
                incident.setStatus(IncidentStatus.CLOSED);
                incident.setClosedAt(now);
                incidents.save(incident);
                events.record(incident.getId(), IncidentEventType.INCIDENT_CLOSED, controllerId,
                        job.getDispatchId(), "Closed after review");
            }
        });
        return job;
    }

    /**
     * Takes a job off its technician before it is reported (#93), to send it to someone else
     * ({@code reassign}) or back to the queue. The job ends CANCELLED and its dispatch WITHDRAWN,
     * so the incident is free to go out again, and the technician is told at once.
     */
    @Transactional
    public Job withdraw(UUID jobId, UUID controllerId, String reason, boolean reassign) {
        Job job = lock(jobId);
        if (!Stage.ACTIVE.statuses().contains(job.getStatus())) {
            throw ApiException.conflict(job.getStatus() == JobStatus.CANCELLED
                    ? "This job has already been taken off the technician."
                    : "Only a job still being worked can be taken off the technician. This one is "
                            + label(job.getStatus()) + ".");
        }
        String why = Strings.blankToNull(Strings.cleanText(reason));
        if (why == null) {
            throw ApiException.badRequest("Say why the job is being taken off the technician.");
        }
        JobStatus from = job.getStatus();
        job.setStatus(JobStatus.CANCELLED);
        job.setCancelledAt(Instant.now());
        job.setCancelledBy(controllerId);
        jobs.save(job);
        record(job, from, JobStatus.CANCELLED, why, controllerId);
        freeTechnician(job);

        dispatches.findById(job.getDispatchId()).ifPresent(dispatch -> {
            dispatch.setStatus(DispatchStatus.WITHDRAWN);
            dispatches.save(dispatch);
            realtime.dispatchChanged(dispatch);
        });

        String technician = users.findById(job.getTechnicianId()).map(User::getName).orElse("the technician");
        Incident incident = incidents.findByIdForUpdate(job.getIncidentId()).orElse(null);
        if (incident != null) {
            if (incident.getStatus() != IncidentStatus.CLOSED) {
                // Back in the queue, unstaffed, until it is dispatched again.
                incident.setStatus(IncidentStatus.NEW);
                incidents.save(incident);
            }
            events.record(incident.getId(), IncidentEventType.JOB_WITHDRAWN, controllerId, job.getDispatchId(),
                    Strings.truncate("Taken off " + technician + (reassign ? " to send to someone else" : "")
                            + ": " + why, 500));
        }

        alerts.raise(new TechnicianAlertService.Alert(
                job.getTechnicianId(),
                reassign ? TechnicianAlertType.JOB_REASSIGNED : TechnicianAlertType.JOB_CANCELLED,
                reassign ? "Job reassigned" : "Job cancelled",
                jobName(incident) + (reassign
                        ? " has been given to another technician. "
                        : " has been cancelled. ")
                        + "You don't need to go to it any more. Reason: " + why,
                job.getId(), null, controllerId));
        log.info("Job {} taken off technician {} by {} (reassign: {})",
                job.getId(), job.getTechnicianId(), controllerId, reassign);
        return job;
    }

    /**
     * A short note from the controller to the technician working the job (#93): it reaches their
     * phone and their alerts, and goes on the incident's event log.
     */
    @Transactional
    public void sendNote(UUID jobId, UUID controllerId, String message) {
        Job job = jobs.findById(jobId).orElseThrow(() -> ApiException.notFound("Job not found"));
        if (!Stage.ACTIVE.statuses().contains(job.getStatus())) {
            throw ApiException.conflict("The technician is no longer working on this job.");
        }
        String text = Strings.blankToNull(Strings.cleanText(message));
        if (text == null) {
            throw ApiException.badRequest("Write the note first.");
        }
        Incident incident = incidents.findById(job.getIncidentId()).orElse(null);
        String from = users.findById(controllerId).map(User::getName).orElse("the controller");
        String technician = users.findById(job.getTechnicianId()).map(User::getName).orElse("the technician");
        alerts.raise(new TechnicianAlertService.Alert(
                job.getTechnicianId(), TechnicianAlertType.CONTROLLER_NOTE,
                "Note from " + from, jobName(incident) + ": " + text,
                job.getId(), null, controllerId));
        if (incident != null) {
            events.record(incident.getId(), IncidentEventType.TECHNICIAN_NOTE_SENT, controllerId,
                    job.getDispatchId(), Strings.truncate("Note to " + technician + ": " + text, 500));
        }
    }

    /** "TC-1042 · Acme Retail", how an alert names a job. */
    static String jobName(Incident incident) {
        return incident == null ? "A job" : IncidentMapper.ticketRef(incident) + " · " + incident.getClientName();
    }

    // --- reads --------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public PageResponse<JobSummaryResponse> list(Stage stage, String query, int page, int size) {
        // The order is in the query (it sorts on the incident's SLA, which the job does not have).
        Pageable pageable = PageRequest.of(Math.clamp(page, 0, PageResponse.MAX_PAGE), Math.clamp(size, 1, 100));

        Page<Job> found = jobs.search(stage.statuses(), likePattern(query), pageable);
        Lookups lookups = lookups(found.getContent());
        return PageResponse.of(found, job -> summary(job, lookups));
    }

    @Transactional(readOnly = true)
    public JobCountsResponse counts() {
        return new JobCountsResponse(
                jobs.countByStatusIn(Stage.ACTIVE.statuses()),
                jobs.countByStatusIn(Stage.REVIEW.statuses()),
                jobs.countByStatusIn(Stage.CLOSED.statuses()));
    }

    @Transactional(readOnly = true)
    public JobDetailResponse detail(UUID jobId) {
        Job job = jobs.findById(jobId).orElseThrow(() -> ApiException.notFound("Job not found"));
        Incident incident = incidents.findById(job.getIncidentId()).orElseThrow();
        Dispatch dispatch = job.getDispatchId() == null
                ? null
                : dispatches.findById(job.getDispatchId()).orElse(null);

        List<JobStatusHistory> trail = history.findByJobIdOrderByChangedAtDesc(jobId).reversed();
        Set<UUID> peopleIds = trail.stream().map(JobStatusHistory::getChangedBy).collect(Collectors.toSet());
        peopleIds.add(job.getTechnicianId());
        if (job.getClosedBy() != null) {
            peopleIds.add(job.getClosedBy());
        }
        Map<UUID, String> names = users.findAllById(peopleIds).stream()
                .collect(Collectors.toMap(User::getId, User::getName));

        List<JobPhoto> jobPhotos = photos.findByJobIdOrderByCreatedAtAsc(jobId);
        Lookups lookups = new Lookups(Map.of(incident.getId(), incident), names,
                Map.of(job.getId(), (long) jobPhotos.size()));

        return new JobDetailResponse(
                summary(job, lookups),
                incident.getContactName(),
                incident.getContactPhone(),
                incident.getSiteLatitude() == null ? null : incident.getSiteLatitude().doubleValue(),
                incident.getSiteLongitude() == null ? null : incident.getSiteLongitude().doubleValue(),
                incident.getIssueType(),
                incident.getDescription(),
                dispatch == null ? null : dispatch.getJobType(),
                dispatch == null ? null : dispatch.getNotesForTechnician(),
                job.getResolutionNotes(),
                job.getRootCause(),
                job.getRecommendations(),
                job.getLabourHours(),
                parts.findByJobId(jobId).stream()
                        .sorted(Comparator.comparing(PartUsed::getCreatedAt))
                        .map(p -> new JobDetailResponse.Part(
                                p.getPartName(), p.getQuantity(), p.getSerialNumber(), p.getPartNumber()))
                        .toList(),
                job.getClosingNotes(),
                job.getClosedBy() == null ? null : names.get(job.getClosedBy()),
                entries(trail, names),
                job.getStatus() == JobStatus.SUBMITTED,
                jobPhotos.stream().map(JobService::photo).toList(),
                signOffOf(job),
                new JobDetailResponse.Travel(
                        job.getTravelMinutes(),
                        job.getOnSiteMinutes(),
                        job.getOnHoldMinutes(),
                        job.getTravelDistanceKm(),
                        job.getTravelDistanceSource(),
                        job.getRouteDriveMinutes()),
                job.getReturnVisitReason() == null
                        ? null
                        : new JobDetailResponse.ReturnVisit(job.getReturnVisitReason(), job.getReturnVisitNotes()));
    }

    private static JobDetailResponse.Photo photo(JobPhoto p) {
        return new JobDetailResponse.Photo(p.getId(), p.getPhase(), p.getCreatedAt(),
                p.getPhase() == PhotoPhase.BEFORE
                        && p.getJobStatus() == JobStatus.COMPLETE);
    }

    private static JobDetailResponse.SignOff signOffOf(Job job) {
        if (job.getSignOffSignedAt() == null) {
            return null;
        }
        return new JobDetailResponse.SignOff(
                job.getSignOffCustomerName(),
                job.getSignOffSignatureKey() != null,
                job.getSignOffWaivedReason(),
                job.getSignOffSignedAt());
    }

    /** How many finished jobs a technician's list carries, after everything still in hand. */
    private static final int RECENT_FINISHED = 20;

    /**
     * A technician's own jobs: everything not yet submitted, then their most recent finished
     * ones. Newest first within each.
     */
    @Transactional(readOnly = true)
    public List<JobSummaryResponse> forTechnician(UUID technicianId) {
        List<Job> mine = jobs.findByTechnicianIdOrderByCreatedAtDesc(technicianId);
        List<Job> shown = new ArrayList<>(mine.stream()
                .filter(j -> Stage.ACTIVE.statuses().contains(j.getStatus())).toList());
        mine.stream()
                .filter(j -> !Stage.ACTIVE.statuses().contains(j.getStatus()))
                .limit(RECENT_FINISHED)
                .forEach(shown::add);
        Lookups lookups = lookups(shown);
        return shown.stream().map(j -> summary(j, lookups)).toList();
    }

    /**
     * A technician's finished jobs (submitted or closed), newest first, a page at a time: the
     * Past jobs screen, which reaches back further than the home screen's list.
     */
    @Transactional(readOnly = true)
    public PageResponse<JobSummaryResponse> pastFor(UUID technicianId, int page, int size) {
        Set<JobStatus> finished = EnumSet.copyOf(Stage.REVIEW.statuses());
        finished.addAll(Stage.CLOSED.statuses());
        Page<Job> found = jobs.findByTechnicianIdAndStatusInOrderByCreatedAtDesc(
                technicianId, finished, PageRequest.of(Math.clamp(page, 0, PageResponse.MAX_PAGE), Math.clamp(size, 1, 50)));
        Lookups lookups = lookups(found.getContent());
        return PageResponse.of(found, job -> summary(job, lookups));
    }

    /** The full job, for the technician who holds it. Anyone else's is "not found". */
    @Transactional(readOnly = true)
    public JobDetailResponse detailFor(UUID jobId, UUID technicianId) {
        Job job = jobs.findById(jobId).orElseThrow(() -> ApiException.notFound("Job not found"));
        requireHolder(job, technicianId);
        return detail(jobId);
    }

    /** Where the technician can take a job from this status, in the order to offer them. */
    public static List<JobStatus> nextSteps(JobStatus from) {
        return List.copyOf(NEXT.getOrDefault(from, Set.of()));
    }

    /** The job's audit trail, oldest first (FR-09). */
    @Transactional(readOnly = true)
    public List<JobDetailResponse.HistoryEntry> history(UUID jobId) {
        if (!jobs.existsById(jobId)) {
            throw ApiException.notFound("Job not found");
        }
        List<JobStatusHistory> trail = history.findByJobIdOrderByChangedAtDesc(jobId).reversed();
        Map<UUID, String> names = users
                .findAllById(trail.stream().map(JobStatusHistory::getChangedBy).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(User::getId, User::getName));
        return entries(trail, names);
    }

    private static List<JobDetailResponse.HistoryEntry> entries(
            List<JobStatusHistory> trail, Map<UUID, String> names) {
        return trail.stream()
                .map(h -> new JobDetailResponse.HistoryEntry(
                        h.getStatus(), h.getPreviousStatus(), h.getReason(),
                        h.getChangedBy(), names.getOrDefault(h.getChangedBy(), "Unknown"),
                        h.getChangedAt()))
                .toList();
    }

    /** The job itself, for callers acting on a technician's behalf (the demo strip). */
    @Transactional(readOnly = true)
    public Job holderOf(UUID jobId) {
        return jobs.findById(jobId).orElseThrow(() -> ApiException.notFound("Job not found"));
    }

    /** The job behind a dispatch, if it has been accepted. */
    @Transactional(readOnly = true)
    public Job forDispatch(UUID dispatchId) {
        return jobs.findByDispatchId(dispatchId).orElse(null);
    }

    // --- internals ----------------------------------------------------------------------------

    /**
     * Records the customer's sign-off: a name and a signature, or the reason no customer could
     * sign. Returns the stored signature's key (null when waived), so a failure can undo it.
     */
    private String signOff(Job job, JobReportRequest.SignOff signOff) {
        if (signOff == null) {
            throw ApiException.badRequest("The customer needs to sign the job card.");
        }
        String waived = Strings.blankToNull(Strings.cleanText(signOff.customerUnavailableReason()));
        String name = Strings.blankToNull(Strings.cleanText(signOff.customerName()));
        String signature = Strings.blankToNull(signOff.signaturePng());
        String key = null;
        if (waived != null) {
            job.setSignOffWaivedReason(waived);
            job.setSignOffCustomerName(name);
        } else {
            if (name == null) {
                throw ApiException.badRequest("Enter the name of the customer signing.");
            }
            if (signature == null) {
                throw ApiException.badRequest("The customer needs to sign the job card.");
            }
            key = proof.storeSignature(job, signature);
            job.setSignOffCustomerName(name);
            job.setSignOffSignatureKey(key);
        }
        job.setSignOffSignedAt(Instant.now());
        return key;
    }

    /** Arrival: the time, where they were, and how far and long the journey was. */
    private void arrive(Job job, Instant now, Double latitude, Double longitude) {
        job.setArrivedAt(now);
        job.setTravelMinutes(minutesBetween(job.getCreatedAt(), now));
        if (latitude != null && longitude != null) {
            job.setArrivalLatitude(BigDecimal.valueOf(latitude));
            job.setArrivalLongitude(BigDecimal.valueOf(longitude));
        }
        // To the site if it was located; otherwise to where the phone said it arrived.
        Incident incident = incidents.findById(job.getIncidentId()).orElse(null);
        BigDecimal toLat = incident != null && incident.getSiteLatitude() != null
                ? incident.getSiteLatitude() : job.getArrivalLatitude();
        BigDecimal toLng = incident != null && incident.getSiteLongitude() != null
                ? incident.getSiteLongitude() : job.getArrivalLongitude();
        RouteEstimator.Estimate estimate =
                routes.estimate(job.getStartLatitude(), job.getStartLongitude(), toLat, toLng);
        if (estimate != null) {
            job.setTravelDistanceKm(estimate.distanceKm());
            job.setTravelDistanceSource(estimate.source());
            job.setRouteDriveMinutes(estimate.driveMinutes());
        }
    }

    /** How long the hold now ending lasted, from when it was put on hold. */
    private int minutesOnHold(Job job, Instant now) {
        return history.findByJobIdOrderByChangedAtDesc(job.getId()).stream()
                .filter(h -> h.getStatus() == JobStatus.ON_HOLD)
                .findFirst()
                .map(h -> minutesBetween(h.getChangedAt(), now))
                .orElse(0);
    }

    private static int minutesBetween(Instant from, Instant to) {
        return from == null || to == null ? 0 : (int) Math.max(0, Duration.between(from, to).toMinutes());
    }

    private Job lock(UUID jobId) {
        return jobs.findByIdForUpdate(jobId).orElseThrow(() -> ApiException.notFound("Job not found"));
    }

    /** Someone else's job is the same "not found" as one that does not exist. */
    private static void requireHolder(Job job, UUID technicianId) {
        if (!job.getTechnicianId().equals(technicianId)) {
            throw ApiException.notFound("Job not found");
        }
    }

    /**
     * When a step happened: the phone's time for one sent late, kept between the job's last change
     * (and {@link #OFFLINE_GRACE} ago) and now; the server's time otherwise.
     */
    private Instant actedAt(Job job, Instant occurredAt) {
        Instant now = Instant.now();
        if (occurredAt == null || !occurredAt.isBefore(now)) {
            return now;
        }
        Instant earliest = now.minus(OFFLINE_GRACE);
        Instant lastChange = history.findByJobIdOrderByChangedAtDesc(job.getId()).stream()
                .findFirst().map(JobStatusHistory::getChangedAt).orElse(job.getCreatedAt());
        if (lastChange != null && lastChange.isAfter(earliest)) {
            earliest = lastChange;
        }
        return occurredAt.isBefore(earliest) ? earliest : occurredAt;
    }

    private void record(Job job, JobStatus previous, JobStatus status, String reason, UUID by) {
        record(job, previous, status, reason, by, Instant.now());
    }

    private void record(Job job, JobStatus previous, JobStatus status, String reason, UUID by, Instant at) {
        JobStatusHistory entry = new JobStatusHistory();
        entry.setChangedAt(at);
        entry.setJobId(job.getId());
        entry.setPreviousStatus(previous);
        entry.setStatus(status);
        entry.setReason(reason);
        entry.setChangedBy(by);
        history.save(entry);
        // Every transition is also a line on the Freshdesk ticket (sent, or only recorded in demo).
        freshdesk.jobChanged(job, previous, status, reason, by);
        realtime.jobChanged(job);
    }

    private void setIncidentStatus(UUID incidentId, IncidentStatus status) {
        incidents.findByIdForUpdate(incidentId).ifPresent(incident -> {
            if (incident.getStatus() != IncidentStatus.CLOSED && incident.getStatus() != status) {
                incident.setStatus(status);
                incidents.save(incident);
            }
        });
    }

    /** Back to AVAILABLE once the work is done, unless they are still committed elsewhere. */
    private void freeTechnician(Job job) {
        if (jobs.existsByTechnicianIdAndStatusIn(job.getTechnicianId(), TECHNICIAN_OCCUPIED)) {
            return;
        }
        profiles.findById(job.getTechnicianId())
                .filter(p -> p.getStatus() == TechnicianStatus.ON_JOB)
                .ifPresent((TechnicianProfile p) -> {
                    p.setStatus(TechnicianStatus.AVAILABLE);
                    profiles.save(p);
                });
    }

    /** The incidents and people a page of jobs refers to, fetched once rather than per row. */
    private record Lookups(Map<UUID, Incident> incidents, Map<UUID, String> names, Map<UUID, Long> photoCounts) {
    }

    private Lookups lookups(Collection<Job> page) {
        if (page.isEmpty()) {
            return new Lookups(Map.of(), Map.of(), Map.of());
        }
        Map<UUID, Incident> byId = new HashMap<>();
        incidents.findAllById(page.stream().map(Job::getIncidentId).collect(Collectors.toSet()))
                .forEach(i -> byId.put(i.getId(), i));
        Map<UUID, String> names = users
                .findAllById(page.stream().map(Job::getTechnicianId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(User::getId, User::getName));
        Map<UUID, Long> photoCounts = new HashMap<>();
        photos.countByJobIds(page.stream().map(Job::getId).collect(Collectors.toSet()))
                .forEach(row -> photoCounts.put((UUID) row[0], (Long) row[1]));
        return new Lookups(byId, names, photoCounts);
    }

    private JobSummaryResponse summary(Job job, Lookups lookups) {
        Incident incident = lookups.incidents().get(job.getIncidentId());
        return new JobSummaryResponse(
                job.getId(),
                job.getIncidentId(),
                incident == null ? null : IncidentMapper.ticketRef(incident),
                incident == null ? null : incident.getClientName(),
                incident == null ? null : incident.getSiteAddress(),
                incident == null ? null : incident.getPriority(),
                incident == null ? null : incident.getSlaDueAt(),
                incident != null && incident.isOverdue(),
                job.getTechnicianId(),
                lookups.names().getOrDefault(job.getTechnicianId(), "Unknown"),
                job.getStatus(),
                job.getCreatedAt(),
                job.getArrivedAt(),
                job.getStartedAt(),
                job.getCompletedAt(),
                job.getSubmittedAt(),
                job.getClosedAt(),
                lookups.photoCounts().getOrDefault(job.getId(), 0L).intValue(),
                job.getSignOffSignatureKey() != null ? Boolean.TRUE
                        : job.getSignOffWaivedReason() != null ? Boolean.FALSE : null);
    }

    /** A lower-case {@code like} pattern for a search box, or empty for none. */
    private static String likePattern(String query) {
        String q = Strings.blankToNull(Strings.cleanText(query));
        if (q == null) {
            return "";
        }
        String escaped = q.toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }

    /** How a status reads in a message: {@code ON_HOLD} becomes "on hold". */
    private static String label(JobStatus status) {
        return status.name().toLowerCase().replace('_', ' ');
    }
}
