package silver.solutions.techconnect.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import silver.solutions.techconnect.dto.response.controller.ReportResponse;
import silver.solutions.techconnect.entity.Incident;
import silver.solutions.techconnect.entity.IncidentPriority;
import silver.solutions.techconnect.entity.IncidentStatus;
import silver.solutions.techconnect.entity.TechnicianStatus;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.service.ReportService;

/**
 * How a visit ends: the parts it used (#89), and whether someone has to go back (#90); and the
 * technician's own figures (#91).
 */
class TechnicianVisitOutcomesIntegrationTest extends AbstractDispatchIntegrationTest {

    private static final String WITH_PARTS = """
            {"resolutionNotes":"Replaced the PoE switch.","rootCause":"Failed switch.",
             "labourHours":2.5,"parts":[
               {"name":"PoE switch","quantity":1,"partNumber":"DS-3E0105P","serialNumber":"SN-77"},
               {"name":"Cat6 patch lead","quantity":3}]}""";

    private static final String RETURN_VISIT = """
            {"resolutionNotes":"Found the failed motor.","rootCause":"Burnt-out gate motor.",
             "labourHours":1.0,"parts":[],
             "returnVisit":{"reason":"PARTS","notes":"Motor ordered, ETA Thursday."}}""";

    @Autowired private ReportService reports;

    @Test
    void partsAreKeptWithTheirNumbersAndReachTheTicketAndTheExport() throws Exception {
        String controller = controllerToken();
        Incident incident = ticketed("PartsCo");
        User technician = technician("parts", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(controller, incident, "ASSIGN", technician));
        String token = tokenFor(technician);

        workToCompleteWithPhotos(token, jobId);
        photo(token, jobId, "PART").andExpect(status().isOk());
        submit(token, jobId, WITH_PARTS).andExpect(status().isOk());

        mvc.perform(get("/v1/controller/jobs/{id}", jobId).header("Authorization", "Bearer " + controller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parts", hasSize(2)))
                .andExpect(jsonPath("$.parts[0].partNumber").value("DS-3E0105P"))
                .andExpect(jsonPath("$.parts[0].serialNumber").value("SN-77"))
                .andExpect(jsonPath("$.parts[1].quantity").value(3))
                .andExpect(jsonPath("$.parts[1].partNumber").doesNotExist())
                .andExpect(jsonPath("$.photos[*].phase", hasItem("PART")));

        mvc.perform(post("/v1/controller/jobs/{id}/close", jobId)
                        .header("Authorization", "Bearer " + controller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        mvc.perform(get("/v1/controller/incidents/{id}/freshdesk-updates", incident.getId())
                        .header("Authorization", "Bearer " + controller))
                .andExpect(jsonPath("$[?(@.event == 'REPORT_SUBMITTED')].body", hasItem(containsString(
                        "- 1 x PoE switch (part no. DS-3E0105P, serial SN-77)\n- 3 x Cat6 patch lead"))))
                .andExpect(jsonPath("$[?(@.event == 'JOB_CLOSED' && @.action == 'NOTE')].body",
                        hasItem(containsString("Parts used:\n- 1 x PoE switch"))))
                .andExpect(jsonPath("$[?(@.action == 'RESOLVE')]", hasSize(1)));

        String csv = mvc.perform(get("/v1/controller/reports/incidents.csv")
                        .header("Authorization", "Bearer " + controller))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(csv).contains("Parts used,Return visit");
        assertThat(csv).contains("1 x PoE switch (part no. DS-3E0105P, serial SN-77); 3 x Cat6 patch lead");
    }

    @Test
    void aPartPhotoIsOptionalAndCanBeTakenOnSite() throws Exception {
        User technician = technician("plate", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(controllerToken(),
                incident("PlateCo", IncidentStatus.NEW, IncidentPriority.LOW), "ASSIGN", technician));
        String token = tokenFor(technician);

        photo(token, jobId, "PART").andExpect(status().isConflict());
        workToCompleteWithPhotos(token, jobId);
        submit(token, jobId, WITH_PARTS).andExpect(status().isOk());
    }

    @Test
    void aReturnVisitKeepsTheIncidentOpenAndFlaggedUntilTheFollowUpIsSent() throws Exception {
        String controller = controllerToken();
        Incident incident = ticketed("ReturnCo");
        User first = technician("first", TechnicianStatus.AVAILABLE);
        UUID firstJob = accept(first, dispatch(controller, incident, "ASSIGN", first));
        String token = tokenFor(first);
        workToCompleteWithPhotos(token, firstJob);

        submit(token, firstJob, RETURN_VISIT)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.returnVisit.reason").value("PARTS"))
                .andExpect(jsonPath("$.detail.returnVisit.notes").value("Motor ordered, ETA Thursday."));

        incident(controller, incident.getId())
                .andExpect(jsonPath("$.returnVisit.jobId").value(firstJob.toString()))
                .andExpect(jsonPath("$.returnVisit.reason").value("PARTS"))
                .andExpect(jsonPath("$.returnVisit.notes").value("Motor ordered, ETA Thursday."));
        mvc.perform(get("/v1/controller/incidents/{id}/events", incident.getId())
                        .header("Authorization", "Bearer " + controller))
                .andExpect(jsonPath("$[*].type", hasItem("RETURN_VISIT_REQUESTED")))
                .andExpect(jsonPath("$[?(@.type == 'RETURN_VISIT_REQUESTED')].summary", hasItem(
                        "Return visit needed (waiting for parts): Motor ordered, ETA Thursday.")));

        // The visit is reviewed and closed as usual; the incident and its ticket stay open.
        mvc.perform(post("/v1/controller/jobs/{id}/close", firstJob)
                        .header("Authorization", "Bearer " + controller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());
        assertThat(incidents.findById(incident.getId()).orElseThrow().getStatus())
                .isNotEqualTo(IncidentStatus.CLOSED);
        mvc.perform(get("/v1/controller/incidents/{id}/freshdesk-updates", incident.getId())
                        .header("Authorization", "Bearer " + controller))
                .andExpect(jsonPath("$[?(@.event == 'REPORT_SUBMITTED')].body", hasItem(containsString(
                        "Return visit needed: Waiting for parts. Motor ordered, ETA Thursday."))))
                .andExpect(jsonPath("$[?(@.event == 'JOB_CLOSED')].body", hasItem(containsString(
                        "A return visit is still needed (waiting for parts)."))))
                .andExpect(jsonPath("$[?(@.action == 'RESOLVE')]", hasSize(0)));

        // The follow-up goes out in one step, though the first visit's dispatch was taken.
        User second = technician("second", TechnicianStatus.AVAILABLE);
        UUID followUp = dispatch(controller, incident, "ASSIGN", second);
        incident(controller, incident.getId())
                .andExpect(jsonPath("$.returnVisit").doesNotExist())
                .andExpect(jsonPath("$.dispatch.id").value(followUp.toString()));
        mvc.perform(get("/v1/controller/incidents/{id}/events", incident.getId())
                        .header("Authorization", "Bearer " + controller))
                .andExpect(jsonPath("$[?(@.type == 'DISPATCH_SENT')].summary",
                        hasItem(containsString("Return visit: Assigned to "))));

        // Its technician sees the first visit, and why they are going back.
        UUID secondJob = accept(second, followUp);
        mvc.perform(get("/v1/technician/jobs/{id}", secondJob).header("Authorization", "Bearer " + tokenFor(second)))
                .andExpect(jsonPath("$.site.previousVisits", hasSize(1)))
                .andExpect(jsonPath("$.site.previousVisits[0].resolutionNotes").value("Found the failed motor."));

        // Closing the follow-up closes the incident.
        String secondToken = tokenFor(second);
        workToCompleteWithPhotos(secondToken, secondJob);
        submit(secondToken, secondJob, WITH_PARTS).andExpect(status().isOk());
        mvc.perform(post("/v1/controller/jobs/{id}/close", secondJob)
                        .header("Authorization", "Bearer " + controller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());
        assertThat(incidents.findById(incident.getId()).orElseThrow().getStatus()).isEqualTo(IncidentStatus.CLOSED);
    }

    @Test
    void aDispatchTakenWithoutAReturnVisitStillBlocksAnother() throws Exception {
        String controller = controllerToken();
        Incident incident = incident("BusyCo", IncidentStatus.NEW, IncidentPriority.LOW);
        User technician = technician("busy", TechnicianStatus.AVAILABLE);
        accept(technician, dispatch(controller, incident, "ASSIGN", technician));

        mvc.perform(post("/v1/controller/dispatches")
                        .header("Authorization", "Bearer " + controller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"incidentId":"%s","dispatchType":"ASSIGN","technicianIds":["%s"]}
                                """.formatted(incident.getId(),
                                technician("other", TechnicianStatus.AVAILABLE).getId())))
                .andExpect(status().isConflict());
    }

    @Test
    void aReturnVisitNeedsToSayWhatItNeeds() throws Exception {
        User technician = technician("vague", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(controllerToken(),
                incident("VagueCo", IncidentStatus.NEW, IncidentPriority.LOW), "ASSIGN", technician));
        String token = tokenFor(technician);
        workToCompleteWithPhotos(token, jobId);

        submit(token, jobId, RETURN_VISIT.replace("Motor ordered, ETA Thursday.", "   "))
                .andExpect(status().isBadRequest());
        submit(token, jobId, RETURN_VISIT.replace("\"PARTS\"", "\"SOMEDAY\""))
                .andExpect(status().isBadRequest());
    }

    @Test
    void myWeekMatchesTheControllersReportAndShowsTheTrackRecord() throws Exception {
        String controller = controllerToken();
        User technician = technician("weekly", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(controller,
                incident("WeekCo", IncidentStatus.NEW, IncidentPriority.HIGH), "ASSIGN", technician));
        String token = tokenFor(technician);
        workToCompleteWithPhotos(token, jobId);
        submit(token, jobId, WITH_PARTS).andExpect(status().isOk());
        mvc.perform(post("/v1/controller/jobs/{id}/close", jobId)
                        .header("Authorization", "Bearer " + controller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        String zone = "Africa/Johannesburg";
        LocalDate today = LocalDate.now(ZoneId.of(zone));
        ReportResponse.TechnicianRow row = reports.technicianRow(technician.getId(),
                ReportService.range(today.with(java.time.DayOfWeek.MONDAY), today, zone));

        String body = mvc.perform(get("/v1/technician/week").param("zone", zone)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zone").value(zone))
                .andExpect(jsonPath("$.periods[*].key").value(org.hamcrest.Matchers.contains(
                        "THIS_WEEK", "LAST_WEEK", "THIS_MONTH")))
                .andExpect(jsonPath("$.periods[0].jobs").value(1))
                .andExpect(jsonPath("$.periods[0].jobsClosed").value(1))
                .andExpect(jsonPath("$.periods[0].offers").value(1))
                .andExpect(jsonPath("$.periods[0].accepted").value(1))
                .andExpect(jsonPath("$.periods[1].jobs").value(0))
                .andExpect(jsonPath("$.trackRecord.days").value(90))
                .andExpect(jsonPath("$.trackRecord.offersSettled").value(1))
                .andExpect(jsonPath("$.trackRecord.offersAccepted").value(1))
                // One settled offer is too few to judge: acceptance counts as neutral.
                .andExpect(jsonPath("$.trackRecord.acceptancePercent").doesNotExist())
                .andExpect(jsonPath("$.trackRecord.jobsClosed").value(1))
                .andExpect(jsonPath("$.trackRecord.points").value(6))
                .andExpect(jsonPath("$.trackRecord.maxPoints").value(15))
                .andReturn().getResponse().getContentAsString();

        assertThat(row.jobs()).isEqualTo(1);
        assertThat((Integer) JsonPath.read(body, "$.periods[0].jobs")).isEqualTo((int) row.jobs());
        Object onSite = JsonPath.read(body, "$.periods[0].onSiteHours");
        assertThat(onSite == null ? null : ((Number) onSite).doubleValue()).isEqualTo(row.onSiteHours());
    }

    @Test
    void myWeekIsTheTechniciansOwn() throws Exception {
        mvc.perform(get("/v1/technician/week").header("Authorization", "Bearer " + controllerToken()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/v1/technician/week").param("zone", "Not/AZone")
                        .header("Authorization", "Bearer "
                                + tokenFor(technician("zoneless", TechnicianStatus.AVAILABLE))))
                .andExpect(status().isBadRequest());
    }

    // --- helpers --------------------------------------------------------------------------------

    private Incident ticketed(String client) {
        Incident incident = incident(client, IncidentStatus.NEW, IncidentPriority.HIGH);
        incident.setFreshdeskTicketId(Long.toString(System.nanoTime()));
        return incidents.save(incident);
    }

    private UUID accept(User technician, UUID dispatchId) throws Exception {
        return UUID.fromString(JsonPath.read(mvc.perform(
                        post("/v1/technician/dispatches/{id}/accept", dispatchId)
                                .header("Authorization", "Bearer " + tokenFor(technician)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.jobId"));
    }

    private ResultActions submit(String token, UUID jobId, String report) throws Exception {
        return mvc.perform(post("/v1/technician/jobs/{id}/submit", jobId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(signed(report)));
    }

    private ResultActions incident(String controller, UUID id) throws Exception {
        return mvc.perform(get("/v1/controller/incidents/{id}", id).header("Authorization", "Bearer " + controller))
                .andExpect(status().isOk());
    }
}
