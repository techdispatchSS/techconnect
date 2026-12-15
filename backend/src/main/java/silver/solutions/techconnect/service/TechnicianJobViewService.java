package silver.solutions.techconnect.service;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import silver.solutions.techconnect.dto.response.controller.JobDetailResponse;
import silver.solutions.techconnect.dto.response.technician.MyJobResponse;
import silver.solutions.techconnect.dto.response.technician.MyJobResponse.Contact;
import silver.solutions.techconnect.dto.response.technician.MyJobResponse.ContactRole;
import silver.solutions.techconnect.dto.response.technician.MyJobResponse.PreviousVisit;
import silver.solutions.techconnect.dto.response.technician.MyJobResponse.Site;
import silver.solutions.techconnect.dto.response.technician.MyJobResponse.TicketFile;
import silver.solutions.techconnect.entity.Dispatch;
import silver.solutions.techconnect.entity.Incident;
import silver.solutions.techconnect.entity.Job;
import silver.solutions.techconnect.entity.JobStatus;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.exception.ApiException;
import silver.solutions.techconnect.integration.freshdesk.FreshdeskClient;
import silver.solutions.techconnect.repository.DispatchRepository;
import silver.solutions.techconnect.repository.IncidentRepository;
import silver.solutions.techconnect.repository.JobRepository;
import silver.solutions.techconnect.repository.UserRepository;
import silver.solutions.techconnect.util.PhoneLinks;
import silver.solutions.techconnect.util.Strings;

/**
 * A job as the technician holding it sees it: the shared job record, plus who to call (#86) and
 * what is known about the site (#87). Contact details are only given while the job is theirs to
 * work; once it is submitted or closed they drop away, and so does how to get into the site.
 */
@Service
public class TechnicianJobViewService {

    private static final Logger log = LoggerFactory.getLogger(TechnicianJobViewService.class);

    /** No longer the technician's to work: reported on, or closed. */
    private static final Set<JobStatus> FINISHED =
            EnumSet.of(JobStatus.SUBMITTED, JobStatus.CLOSED, JobStatus.CANCELLED);

    private final JobService jobService;
    private final JobRepository jobs;
    private final IncidentRepository incidents;
    private final DispatchRepository dispatches;
    private final UserRepository users;
    private final ObjectProvider<FreshdeskClient> freshdesk;
    private final String controlRoomPhone;

    public TechnicianJobViewService(
            JobService jobService,
            JobRepository jobs,
            IncidentRepository incidents,
            DispatchRepository dispatches,
            UserRepository users,
            ObjectProvider<FreshdeskClient> freshdesk,
            @Value("${techconnect.control-room-phone:}") String controlRoomPhone) {
        this.jobService = jobService;
        this.jobs = jobs;
        this.incidents = incidents;
        this.dispatches = dispatches;
        this.users = users;
        this.freshdesk = freshdesk;
        this.controlRoomPhone = Strings.blankToNull(controlRoomPhone);
    }

    @Transactional(readOnly = true)
    public MyJobResponse view(UUID jobId, UUID technicianId) {
        JobDetailResponse detail = jobService.detailFor(jobId, technicianId);
        Job job = jobs.findById(jobId).orElseThrow();
        Incident incident = incidents.findById(job.getIncidentId()).orElseThrow();
        Dispatch dispatch = job.getDispatchId() == null
                ? null
                : dispatches.findById(job.getDispatchId()).orElse(null);

        boolean finished = FINISHED.contains(job.getStatus());
        return new MyJobResponse(
                finished ? detail.withoutContact() : detail,
                JobService.nextSteps(job.getStatus()),
                finished ? List.of() : contacts(incident, dispatch),
                site(job, incident, dispatch, technicianId, finished));
    }

    /**
     * The files on the job's Freshdesk ticket. Empty for an incident logged by hand or a
     * simulated ticket; a 503 if Freshdesk can't be reached just now.
     */
    @Transactional(readOnly = true)
    public List<TicketFile> ticketFiles(UUID jobId, UUID technicianId) {
        jobService.detailFor(jobId, technicianId); // theirs, or "not found"
        Job job = jobs.findById(jobId).orElseThrow();
        Incident incident = incidents.findById(job.getIncidentId()).orElseThrow();
        Long ticket = ticketNumber(incident);
        FreshdeskClient client = freshdesk.getIfAvailable();
        if (ticket == null || client == null) {
            return List.of();
        }
        try {
            return client.attachments(ticket).stream()
                    .map(a -> new TicketFile(a.name(), a.contentType(), a.size(), a.url()))
                    .toList();
        } catch (RuntimeException e) {
            log.warn("Could not list the files on ticket {}: {}", ticket, e.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Couldn't reach Freshdesk for the ticket's files. Try again in a minute.");
        }
    }

    private List<Contact> contacts(Incident incident, Dispatch dispatch) {
        List<Contact> found = new ArrayList<>();
        add(found, ContactRole.SITE, incident.getContactName(), incident.getContactPhone());
        if (dispatch != null && dispatch.getCreatedBy() != null) {
            users.findById(dispatch.getCreatedBy())
                    .ifPresent(c -> add(found, ContactRole.CONTROLLER, c.getName(), c.getPhone()));
        }
        add(found, ContactRole.CONTROL_ROOM, "Control room", controlRoomPhone);
        return found;
    }

    /** Only a contact with a number: a name alone gives the technician nothing to tap. */
    private static void add(List<Contact> into, ContactRole role, String name, String phone) {
        String number = Strings.blankToNull(phone);
        if (number != null) {
            into.add(new Contact(role, Strings.blankToNull(name), number, PhoneLinks.whatsapp(number)));
        }
    }

    /** How to get in (gate codes, keys) goes the same way as the contacts once the job is done. */
    private Site site(
            Job job, Incident incident, Dispatch dispatch, UUID technicianId, boolean finished) {
        return new Site(
                finished ? null : incident.getAccessNotes(),
                incident.getInfrastructureType(),
                incident.getInventoryNotes(),
                incident.getAdditionalNotes(),
                finished || dispatch == null ? null : Strings.blankToNull(dispatch.getSiteContact()),
                ticketNumber(incident) != null && freshdesk.getIfAvailable() != null,
                previousVisits(job, incident, technicianId));
    }

    /**
     * The latest finished jobs at the same address, and earlier jobs on this same incident (a
     * return visit), newest first.
     */
    private List<PreviousVisit> previousVisits(Job job, Incident incident, UUID technicianId) {
        List<UUID> incidentIds = new ArrayList<>();
        incidentIds.add(incident.getId());
        String address = Strings.blankToNull(incident.getSiteAddress());
        if (address != null) {
            incidentIds.addAll(incidents.findOtherIdsAtAddress(incident.getId(), address));
        }
        List<Job> earlier = jobs.findTop5ByIncidentIdInAndIdNotAndStatusInOrderByCreatedAtDesc(
                incidentIds, job.getId(), FINISHED);
        Map<UUID, String> names = users
                .findAllById(earlier.stream().map(Job::getTechnicianId).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(User::getId, User::getName, (a, b) -> a));
        Function<Job, java.time.Instant> when = j -> j.getCompletedAt() != null
                ? j.getCompletedAt()
                : j.getSubmittedAt() != null ? j.getSubmittedAt() : j.getCreatedAt();
        return earlier.stream()
                .map(j -> new PreviousVisit(
                        when.apply(j),
                        names.getOrDefault(j.getTechnicianId(), "A technician"),
                        j.getTechnicianId().equals(technicianId),
                        j.getStatus(),
                        j.getResolutionNotes(),
                        j.getRootCause(),
                        j.getRecommendations()))
                .toList();
    }

    /** Freshdesk's ticket number; null for an incident logged by hand or a simulated ticket. */
    private static Long ticketNumber(Incident incident) {
        String id = incident.getFreshdeskTicketId();
        if (id == null || !id.chars().allMatch(Character::isDigit) || id.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
