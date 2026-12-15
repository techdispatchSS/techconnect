package silver.solutions.techconnect.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import silver.solutions.techconnect.application.TestFiles;
import silver.solutions.techconnect.entity.Incident;
import silver.solutions.techconnect.entity.IncidentPriority;
import silver.solutions.techconnect.entity.IncidentStatus;
import silver.solutions.techconnect.entity.JobStatus;
import silver.solutions.techconnect.entity.TechnicianStatus;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.entity.UserRole;
import silver.solutions.techconnect.entity.UserStatus;
import silver.solutions.techconnect.repository.JobPhotoRepository;
import silver.solutions.techconnect.repository.JobRepository;
import silver.solutions.techconnect.repository.JobStatusHistoryRepository;

/**
 * What the technician needs on a job beyond the steps: who to call (#86), what is known about the
 * site (#87), and actions sent late or twice from a phone that lost signal (#88).
 */
class TechnicianJobEssentialsIntegrationTest extends AbstractDispatchIntegrationTest {

    private static final String REPORT = """
            {"resolutionNotes":"Reset the gate motor.","rootCause":"Tripped breaker.",
             "recommendations":"Fit a surge arrestor.","labourHours":1.0,"parts":[]}""";

    @Autowired private JobRepository jobs;
    @Autowired private JobStatusHistoryRepository history;
    @Autowired private JobPhotoRepository photos;

    @Test
    void contactsAreThereWhileTheJobIsHeldAndGoneOnceItIsSubmitted() throws Exception {
        User controller = controllerWithPhone("011 555 0100");
        Incident incident = incident("CallCo", IncidentStatus.NEW, IncidentPriority.HIGH);
        incident.setContactName("Sipho");
        incident.setContactPhone("082 000 0000");
        incidents.save(incident);
        User technician = technician("caller", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(tokenFor(controller), incident, "ASSIGN", technician));
        String token = tokenFor(technician);

        job(token, jobId)
                .andExpect(jsonPath("$.contacts", hasSize(2)))
                .andExpect(jsonPath("$.contacts[0].role").value("SITE"))
                .andExpect(jsonPath("$.contacts[0].name").value("Sipho"))
                .andExpect(jsonPath("$.contacts[0].phone").value("082 000 0000"))
                .andExpect(jsonPath("$.contacts[0].whatsapp").value("27820000000"))
                .andExpect(jsonPath("$.contacts[1].role").value("CONTROLLER"))
                .andExpect(jsonPath("$.contacts[1].name").value("Phone Controller"))
                .andExpect(jsonPath("$.contacts[1].whatsapp").value("27115550100"));

        workToCompleteWithPhotos(token, jobId);
        mvc.perform(post("/v1/technician/jobs/{id}/submit", jobId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signed(REPORT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contacts", empty()))
                .andExpect(jsonPath("$.detail.contactName").doesNotExist())
                .andExpect(jsonPath("$.detail.contactPhone").doesNotExist());
    }

    @Test
    void aContactWithoutANumberIsLeftOut() throws Exception {
        Incident incident = incident("NoNumberCo", IncidentStatus.NEW, IncidentPriority.LOW);
        incident.setContactName("Lerato");
        incidents.save(incident);
        User technician = technician("nonumber", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(controllerToken(), incident, "ASSIGN", technician));

        job(tokenFor(technician), jobId).andExpect(jsonPath("$.contacts", empty()));
    }

    @Test
    void theControllersSiteNotesReachTheTechnician() throws Exception {
        String controller = controllerToken();
        Incident incident = incident("NotesCo", IncidentStatus.NEW, IncidentPriority.MEDIUM);
        mvc.perform(put("/v1/controller/incidents/{id}/site-notes", incident.getId())
                        .header("Authorization", "Bearer " + controller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"accessNotes":"Gate code 1234, keys at reception.",
                                 "infrastructureType":"Hikvision NVR",
                                 "inventoryNotes":"Spare PoE switch in the store room."}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessNotes").value("Gate code 1234, keys at reception."))
                .andExpect(jsonPath("$.infrastructureType").value("Hikvision NVR"));

        User technician = technician("notes", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(controller, incident, "ASSIGN", technician));

        job(tokenFor(technician), jobId)
                .andExpect(jsonPath("$.site.accessNotes").value("Gate code 1234, keys at reception."))
                .andExpect(jsonPath("$.site.infrastructureType").value("Hikvision NVR"))
                .andExpect(jsonPath("$.site.inventoryNotes").value("Spare PoE switch in the store room."))
                .andExpect(jsonPath("$.site.hasTicketFiles").value(false))
                .andExpect(jsonPath("$.site.previousVisits", empty()));

        // Once the job is taken off them, how to get in is no longer theirs to see.
        mvc.perform(post("/v1/controller/jobs/{id}/withdraw", jobId)
                        .header("Authorization", "Bearer " + controller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Off sick\",\"reassign\":false}"))
                .andExpect(status().isOk());
        job(tokenFor(technician), jobId)
                .andExpect(jsonPath("$.site.accessNotes").doesNotExist())
                .andExpect(jsonPath("$.site.infrastructureType").value("Hikvision NVR"));

        // A blank note clears it.
        mvc.perform(put("/v1/controller/incidents/{id}/site-notes", incident.getId())
                        .header("Authorization", "Bearer " + controller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accessNotes\":\"  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessNotes").doesNotExist());
    }

    @Test
    void siteNotesAreTheControllersToEdit() throws Exception {
        Incident incident = incident("GuardedCo", IncidentStatus.NEW, IncidentPriority.LOW);
        mvc.perform(put("/v1/controller/incidents/{id}/site-notes", incident.getId())
                        .header("Authorization", "Bearer "
                                + tokenFor(technician("snoop", TechnicianStatus.AVAILABLE)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accessNotes\":\"x\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void earlierVisitsToTheSameAddressAreShown() throws Exception {
        String controller = controllerToken();
        Incident first = incident("RepeatCo", IncidentStatus.NEW, IncidentPriority.HIGH);
        first.setSiteAddress("12 Main Road, Sandton");
        incidents.save(first);
        User earlier = technician("earlier", TechnicianStatus.AVAILABLE);
        UUID firstJob = accept(earlier, dispatch(controller, first, "ASSIGN", earlier));
        String earlierToken = tokenFor(earlier);
        workToCompleteWithPhotos(earlierToken, firstJob);
        mvc.perform(post("/v1/technician/jobs/{id}/submit", firstJob)
                        .header("Authorization", "Bearer " + earlierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signed(REPORT)))
                .andExpect(status().isOk());

        Incident second = incident("RepeatCo", IncidentStatus.NEW, IncidentPriority.HIGH);
        second.setSiteAddress("  12 MAIN ROAD, sandton ");
        incidents.save(second);
        User now = technician("now", TechnicianStatus.AVAILABLE);
        UUID secondJob = accept(now, dispatch(controller, second, "ASSIGN", now));

        job(tokenFor(now), secondJob)
                .andExpect(jsonPath("$.site.previousVisits", hasSize(1)))
                .andExpect(jsonPath("$.site.previousVisits[0].technicianName").value(earlier.getName()))
                .andExpect(jsonPath("$.site.previousVisits[0].byYou").value(false))
                .andExpect(jsonPath("$.site.previousVisits[0].status").value("SUBMITTED"))
                .andExpect(jsonPath("$.site.previousVisits[0].resolutionNotes").value("Reset the gate motor."))
                .andExpect(jsonPath("$.site.previousVisits[0].rootCause").value("Tripped breaker."));
    }

    @Test
    void anIncidentWithoutATicketHasNoFilesAndAnotherTechniciansJobIsNotFound() throws Exception {
        Incident incident = incident("FilesCo", IncidentStatus.NEW, IncidentPriority.LOW);
        User technician = technician("files", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(controllerToken(), incident, "ASSIGN", technician));

        mvc.perform(get("/v1/technician/jobs/{id}/ticket-files", jobId)
                        .header("Authorization", "Bearer " + tokenFor(technician)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", empty()));
        mvc.perform(get("/v1/technician/jobs/{id}/ticket-files", jobId)
                        .header("Authorization", "Bearer "
                                + tokenFor(technician("other", TechnicianStatus.AVAILABLE))))
                .andExpect(status().isNotFound());
    }

    @Test
    void aStepSavedOfflineKeepsWhenItWasTapped() throws Exception {
        User technician = technician("offline", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(
                controllerToken(), incident("OfflineCo", IncidentStatus.NEW, IncidentPriority.HIGH),
                "ASSIGN", technician));
        String token = tokenFor(technician);
        // History can't be rewritten, so leave a gap after accepting to date the step inside.
        Thread.sleep(2_000);

        Instant tapped = Instant.now().minus(Duration.ofMillis(1_500)).truncatedTo(ChronoUnit.MILLIS);
        move(token, jobId, "ON_SITE", tapped, null).andExpect(status().isOk());
        assertThat(latest(jobId).getChangedAt()).isCloseTo(tapped, within());
        assertThat(jobs.findById(jobId).orElseThrow().getArrivedAt()).isCloseTo(tapped, within());

        // Never before the job's last change, nor in the future.
        Instant beforeLast = Instant.now().minus(Duration.ofDays(3));
        move(token, jobId, "WORK_STARTED", beforeLast, null).andExpect(status().isOk());
        assertThat(latest(jobId).getChangedAt()).isCloseTo(tapped, within());

        Instant future = Instant.now().plus(Duration.ofHours(2));
        move(token, jobId, "COMPLETE", future, null).andExpect(status().isOk());
        assertThat(latest(jobId).getChangedAt()).isBefore(Instant.now().plusSeconds(1));
    }

    @Test
    void anActionSentTwiceWithTheSameKeyHappensOnce() throws Exception {
        User technician = technician("twice", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(
                controllerToken(), incident("TwiceCo", IncidentStatus.NEW, IncidentPriority.HIGH),
                "ASSIGN", technician));
        String token = tokenFor(technician);

        move(token, jobId, "ON_SITE", null, "step-key-0001").andExpect(status().isOk());
        // The retry is answered with the job as it stands, not a 409 for an "illegal" step.
        move(token, jobId, "ON_SITE", null, "step-key-0001")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.job.status").value("ON_SITE"));
        assertThat(history.findByJobIdOrderByChangedAtDesc(jobId).stream()
                .filter(h -> h.getStatus() == JobStatus.ON_SITE)).hasSize(1);

        for (int i = 0; i < 2; i++) {
            mvc.perform(multipart("/v1/technician/jobs/{id}/photos", jobId)
                            .file(new MockMultipartFile("file", "site.jpg", "image/jpeg", TestFiles.jpeg()))
                            .param("phase", "BEFORE")
                            .header("Idempotency-Key", "photo-key-0001")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.detail.photos", hasSize(1)));
        }
        assertThat(photos.findByJobIdOrderByCreatedAtAsc(jobId)).hasSize(1);

        move(token, jobId, "WORK_STARTED", null, "bad key!").andExpect(status().isBadRequest());
        move(token, jobId, "WORK_STARTED", null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextSteps", containsInAnyOrder("COMPLETE", "ON_HOLD")));
    }

    @Test
    void aFailedActionLeavesItsKeySoItCanBeTriedAgain() throws Exception {
        User technician = technician("retry", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(
                controllerToken(), incident("RetryCo", IncidentStatus.NEW, IncidentPriority.HIGH),
                "ASSIGN", technician));
        String token = tokenFor(technician);

        // Too early: the job is still en route, so starting work is refused...
        move(token, jobId, "WORK_STARTED", null, "retry-key-0001").andExpect(status().isConflict());
        move(token, jobId, "ON_SITE", null, null).andExpect(status().isOk());
        // ...and the same key works once it is allowed.
        move(token, jobId, "WORK_STARTED", null, "retry-key-0001")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.job.status").value("WORK_STARTED"));
    }

    // --- helpers --------------------------------------------------------------------------------

    private User controllerWithPhone(String phone) {
        User controller = new User();
        controller.setEmail(unique("phonecontroller"));
        controller.setName("Phone Controller");
        controller.setPhone(phone);
        controller.setRole(UserRole.CONTROLLER);
        controller.setStatus(UserStatus.ACTIVE);
        controller.setPasswordHash(passwordEncoder.encode(PASSWORD));
        return users.save(controller);
    }

    private UUID accept(User technician, UUID dispatchId) throws Exception {
        return UUID.fromString(JsonPath.read(mvc.perform(
                        post("/v1/technician/dispatches/{id}/accept", dispatchId)
                                .header("Authorization", "Bearer " + tokenFor(technician)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.jobId"));
    }

    private ResultActions job(String token, UUID jobId) throws Exception {
        return mvc.perform(get("/v1/technician/jobs/{id}", jobId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    private ResultActions move(String token, UUID jobId, String status, Instant occurredAt, String key)
            throws Exception {
        String body = occurredAt == null
                ? "{\"status\":\"%s\"}".formatted(status)
                : "{\"status\":\"%s\",\"occurredAt\":\"%s\"}".formatted(status, occurredAt);
        var request = put("/v1/technician/jobs/{id}/status", jobId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (key != null) {
            request = request.header("Idempotency-Key", key);
        }
        return mvc.perform(request);
    }

    private silver.solutions.techconnect.entity.JobStatusHistory latest(UUID jobId) {
        return history.findByJobIdOrderByChangedAtDesc(jobId).getFirst();
    }

    private static org.assertj.core.data.TemporalUnitOffset within() {
        return org.assertj.core.api.Assertions.within(1, ChronoUnit.SECONDS);
    }
}
