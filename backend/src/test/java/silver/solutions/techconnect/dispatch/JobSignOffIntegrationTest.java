package silver.solutions.techconnect.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import silver.solutions.techconnect.application.TestFiles;
import silver.solutions.techconnect.entity.DistanceSource;
import silver.solutions.techconnect.entity.Incident;
import silver.solutions.techconnect.entity.IncidentPriority;
import silver.solutions.techconnect.entity.IncidentStatus;
import silver.solutions.techconnect.entity.Job;
import silver.solutions.techconnect.entity.TechnicianProfile;
import silver.solutions.techconnect.entity.TechnicianStatus;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.repository.JobRepository;

/** The customer's sign-off on the job card, the before and after photos, and travel figures. */
class JobSignOffIntegrationTest extends AbstractDispatchIntegrationTest {

    private static final String REPORT = """
            {"resolutionNotes":"Replaced it.","rootCause":"Failed switch.","labourHours":1}""";

    @Autowired private JobRepository jobs;

    private String controller;

    /** Accepted by a technician who reported their position in Johannesburg a minute ago. */
    private UUID acceptedJob(User technician) throws Exception {
        TechnicianProfile profile = technicianProfiles.findById(technician.getId()).orElseThrow();
        profile.setLastLatitude(new BigDecimal("-26.204100"));
        profile.setLastLongitude(new BigDecimal("28.047300"));
        profile.setLastLocationAt(Instant.now().minusSeconds(60));
        technicianProfiles.save(profile);

        Incident incident = incident("SignCo", IncidentStatus.NEW, IncidentPriority.HIGH);
        // Sandton: about 10.8 km north of where the technician set off.
        incident.setSiteLatitude(new BigDecimal("-26.107600"));
        incident.setSiteLongitude(new BigDecimal("28.056700"));
        incidents.save(incident);
        controller = controllerToken();
        UUID dispatchId = dispatch(controller, incident, "ASSIGN", technician);
        mvc.perform(post("/v1/technician/dispatches/{id}/accept", dispatchId)
                        .header("Authorization", "Bearer " + tokenFor(technician)))
                .andExpect(status().isOk());
        return jobs.findByDispatchId(dispatchId).orElseThrow().getId();
    }

    @Test
    void aSignedJobCardCarriesTheNameTheSignatureAndThePhotosToTheController() throws Exception {
        User technician = technician("signer", TechnicianStatus.AVAILABLE);
        UUID jobId = acceptedJob(technician);
        String token = tokenFor(technician);
        workToCompleteWithPhotos(token, jobId);

        Instant before = Instant.now();
        submit(token, jobId, signed(REPORT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.job.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.detail.signOff.customerName").value("Thandi Mokoena"))
                .andExpect(jsonPath("$.detail.signOff.hasSignature").value(true))
                .andExpect(jsonPath("$.detail.signOff.waivedReason").doesNotExist())
                .andExpect(jsonPath("$.detail.photos", hasSize(4)))
                .andExpect(jsonPath("$.detail.photos[0].phase").value("BEFORE"))
                .andExpect(jsonPath("$.detail.photos[0].takenAfterWork").value(false))
                .andExpect(jsonPath("$.detail.photos[3].phase").value("AFTER"));

        Job job = jobs.findById(jobId).orElseThrow();
        assertThat(job.getSignOffSignedAt()).isAfterOrEqualTo(before.minusSeconds(1));

        String detail = mvc.perform(get("/v1/controller/jobs/{id}", jobId)
                        .header("Authorization", "Bearer " + controller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signOff.customerName").value("Thandi Mokoena"))
                .andExpect(jsonPath("$.photos", hasSize(4)))
                .andReturn().getResponse().getContentAsString();

        mvc.perform(get("/v1/controller/jobs/{id}/signature", jobId)
                        .header("Authorization", "Bearer " + controller))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(content().bytes(TestFiles.png()));
        String photoId = JsonPath.read(detail, "$.photos[0].id");
        mvc.perform(get("/v1/controller/jobs/{id}/photos/{photoId}", jobId, photoId)
                        .header("Authorization", "Bearer " + controller))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG));
        // The technician sees their own; nobody else's.
        mvc.perform(get("/v1/technician/jobs/{id}/signature", jobId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        String stranger = tokenFor(technician("peeker", TechnicianStatus.AVAILABLE));
        mvc.perform(get("/v1/technician/jobs/{id}/photos/{photoId}", jobId, photoId)
                        .header("Authorization", "Bearer " + stranger))
                .andExpect(status().isNotFound());

        // Submitted: the photos can no longer change.
        mvc.perform(delete("/v1/technician/jobs/{id}/photos/{photoId}", jobId, photoId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict());
    }

    @Test
    void reviewRowsShowTheProofAndPastJobsListOnlyFinishedWork() throws Exception {
        User technician = technician("prover", TechnicianStatus.AVAILABLE);
        String token = tokenFor(technician);
        UUID done = acceptedJob(technician);
        workToCompleteWithPhotos(token, done);
        submit(token, done, signed(REPORT)).andExpect(status().isOk());
        UUID inHand = acceptedJob(technician);

        mvc.perform(get("/v1/controller/jobs").param("stage", "REVIEW")
                        .param("q", technician.getName())
                        .header("Authorization", "Bearer " + controller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id == '" + done + "')].photoCount").value(4))
                .andExpect(jsonPath("$.content[?(@.id == '" + done + "')].signedOff").value(true));

        mvc.perform(get("/v1/technician/jobs/past").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(done.toString()))
                .andExpect(jsonPath("$.content[0].status").value("SUBMITTED"));
        mvc.perform(get("/v1/technician/jobs/{id}", inHand).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.job.photoCount").value(0))
                .andExpect(jsonPath("$.detail.job.signedOff").doesNotExist());
    }

    @Test
    void theCardCannotGoInWithoutThePhotosOrTheCustomersSignOff() throws Exception {
        User technician = technician("unsigned", TechnicianStatus.AVAILABLE);
        UUID jobId = acceptedJob(technician);
        String token = tokenFor(technician);
        move(token, jobId, "ON_SITE");
        photo(token, jobId, "BEFORE").andExpect(status().isOk());
        move(token, jobId, "WORK_STARTED");
        move(token, jobId, "COMPLETE");

        submit(token, jobId, signed(REPORT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(
                        "Add at least 1 photo from before the work and 1 from after it (you have 1 before and 0 after)."));

        // A "before" photo sent once the work is done is kept, but marked as such.
        photo(token, jobId, "BEFORE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.photos[1].takenAfterWork").value(true));
        photo(token, jobId, "AFTER").andExpect(status().isOk());
        photo(token, jobId, "AFTER").andExpect(status().isOk());

        submit(token, jobId, REPORT)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("The customer needs to sign the job card."));
        submit(token, jobId, REPORT.replace("}", ",\"signOff\":{\"customerName\":\"Thandi\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("The customer needs to sign the job card."));
        submit(token, jobId, REPORT.replace("}", ",\"signOff\":{\"signaturePng\":\"" + SIGNATURE + "\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Enter the name of the customer signing."));
        submit(token, jobId, REPORT.replace("}",
                        ",\"signOff\":{\"customerName\":\"Thandi\",\"signaturePng\":\"bm90IGEgcG5n\"}}"))
                .andExpect(status().isBadRequest());
        assertThat(jobs.findById(jobId).orElseThrow().getSignOffSignedAt()).isNull();

        // Nobody there to sign: the reason stands in for the signature.
        submit(token, jobId, REPORT.replace("}",
                        ",\"signOff\":{\"customerUnavailableReason\":\"Site manager left before we finished\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.signOff.waivedReason").value("Site manager left before we finished"))
                .andExpect(jsonPath("$.detail.signOff.hasSignature").value(false))
                .andExpect(jsonPath("$.detail.signOff.signedAt").isNotEmpty());
        mvc.perform(get("/v1/controller/jobs/{id}/signature", jobId)
                        .header("Authorization", "Bearer " + controller))
                .andExpect(status().isNotFound());
    }

    @Test
    void photosFollowTheJobAlongAndOnlyImagesAreTaken() throws Exception {
        User technician = technician("snapper", TechnicianStatus.AVAILABLE);
        UUID jobId = acceptedJob(technician);
        String token = tokenFor(technician);

        photo(token, jobId, "BEFORE")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Before photos can be added once you are on site."));
        move(token, jobId, "ON_SITE");
        photo(token, jobId, "AFTER")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("After photos can be added once the work is complete."));
        mvc.perform(multipart("/v1/technician/jobs/{id}/photos", jobId)
                        .file(new MockMultipartFile("file", "notes.pdf", "application/pdf", TestFiles.pdf()))
                        .param("phase", "BEFORE")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("The photo must be a JPG or PNG image."));

        String last = null;
        for (int i = 0; i < 2; i++) {
            last = photo(token, jobId, "BEFORE").andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
        }
        photo(token, jobId, "BEFORE")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("There are already 2 before photos. Remove one to add another."));

        String photoId = JsonPath.read(last, "$.detail.photos[1].id");
        mvc.perform(delete("/v1/technician/jobs/{id}/photos/{photoId}", jobId, photoId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.photos", hasSize(1)));

        String stranger = tokenFor(technician("intruder", TechnicianStatus.AVAILABLE));
        photo(stranger, jobId, "BEFORE").andExpect(status().isNotFound());
    }

    @Test
    void travelAndOnSiteTimeAndDistanceAreRecordedFromTheStatusChanges() throws Exception {
        User technician = technician("traveller", TechnicianStatus.AVAILABLE);
        UUID jobId = acceptedJob(technician);
        String token = tokenFor(technician);

        mvc.perform(put("/v1/technician/jobs/{id}/status", jobId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ON_SITE\",\"latitude\":-26.1077,\"longitude\":28.0568}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.travel.travelMinutes").value(0))
                // No routing service in tests: a straight line, and said so.
                .andExpect(jsonPath("$.detail.travel.distanceSource").value("STRAIGHT_LINE"))
                .andExpect(jsonPath("$.detail.travel.distanceKm", closeTo(10.8, 0.3)))
                .andExpect(jsonPath("$.detail.travel.routeDriveMinutes").doesNotExist());
        move(token, jobId, "WORK_STARTED");
        mvc.perform(put("/v1/technician/jobs/{id}/status", jobId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ON_HOLD\",\"reason\":\"Waiting for parts\"}"))
                .andExpect(status().isOk());
        move(token, jobId, "WORK_RESUMED");
        move(token, jobId, "COMPLETE");

        Job job = jobs.findById(jobId).orElseThrow();
        assertThat(job.getArrivalLatitude()).isEqualByComparingTo("-26.1077");
        assertThat(job.getStartLatitude()).isEqualByComparingTo("-26.2041");
        assertThat(job.getTravelDistanceSource()).isEqualTo(DistanceSource.STRAIGHT_LINE);
        assertThat(job.getOnSiteMinutes()).isZero();
        assertThat(job.getOnHoldMinutes()).isZero();

        mvc.perform(get("/v1/controller/reports/summary").header("Authorization", "Bearer " + controller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.travel.straightLineDistances").isNumber())
                .andExpect(jsonPath("$.byTechnician[?(@.technicianId == '%s')].distanceKm"
                        .formatted(technician.getId())).value(hasItem(closeTo(10.8, 0.3))));
    }

    @Test
    void aStalePositionAtAcceptIsNotTakenAsWhereTheTechnicianSetOffFrom() throws Exception {
        // The fixture technician has a position but no time it was reported.
        User technician = technician("stale", TechnicianStatus.AVAILABLE);
        Incident incident = incident("StaleCo", IncidentStatus.NEW, IncidentPriority.LOW);
        UUID dispatchId = dispatch(controllerToken(), incident, "ASSIGN", technician);
        String token = tokenFor(technician);
        mvc.perform(post("/v1/technician/dispatches/{id}/accept", dispatchId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        UUID jobId = jobs.findByDispatchId(dispatchId).orElseThrow().getId();

        move(token, jobId, "ON_SITE")
                .andExpect(jsonPath("$.detail.travel.travelMinutes").value(0))
                .andExpect(jsonPath("$.detail.travel.distanceKm").doesNotExist())
                .andExpect(jsonPath("$.detail.travel.distanceSource").doesNotExist());
    }

    @Test
    void theDemoReportNeedsNoPhotosAndShowsNoSignOff() throws Exception {
        User technician = technician("demo", TechnicianStatus.AVAILABLE);
        UUID jobId = acceptedJob(technician);
        String token = tokenFor(technician);
        move(token, jobId, "ON_SITE");
        move(token, jobId, "WORK_STARTED");
        move(token, jobId, "COMPLETE");

        mvc.perform(post("/v1/controller/simulation/jobs/{id}/report", jobId)
                        .header("Authorization", "Bearer " + controller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.job.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.signOff").doesNotExist())
                .andExpect(jsonPath("$.photos", hasSize(0)));
    }

    private ResultActions submit(String token, UUID jobId, String body) throws Exception {
        return mvc.perform(post("/v1/technician/jobs/{id}/submit", jobId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions move(String token, UUID jobId, String status) throws Exception {
        return mvc.perform(put("/v1/technician/jobs/{id}/status", jobId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"%s\"}".formatted(status)))
                .andExpect(status().isOk());
    }
}
