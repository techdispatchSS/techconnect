package silver.solutions.techconnect.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import silver.solutions.techconnect.application.TestFiles;
import silver.solutions.techconnect.entity.DispatchStatus;
import silver.solutions.techconnect.entity.Incident;
import silver.solutions.techconnect.entity.IncidentPriority;
import silver.solutions.techconnect.entity.IncidentStatus;
import silver.solutions.techconnect.entity.TechnicianDocument;
import silver.solutions.techconnect.entity.TechnicianStatus;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.entity.UserRole;
import silver.solutions.techconnect.entity.UserStatus;
import silver.solutions.techconnect.integration.push.PushSender;
import silver.solutions.techconnect.repository.TechnicianDocumentRepository;
import silver.solutions.techconnect.service.TechnicianDocumentService;

/**
 * A technician's documents and their expiry reminders (#92), and the alerts that tell them when a
 * job they hold is taken off them, changes, or comes with a note from the controller (#93).
 */
class TechnicianDocumentsAlertsIntegrationTest extends AbstractDispatchIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Africa/Johannesburg");

    @MockitoBean private PushSender sender;
    @Autowired private TechnicianDocumentService documentService;
    @Autowired private TechnicianDocumentRepository documents;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired private org.springframework.transaction.support.TransactionTemplate transaction;

    @BeforeEach
    void pushesSucceed() {
        clearInvocations(sender, notifications);
        when(sender.send(anyString(), any())).thenReturn(PushSender.Result.SENT);
    }

    // --- #93 ----------------------------------------------------------------------------------

    @Test
    void takingAJobOffTheTechnicianTellsThemAndFreesTheIncidentForSomeoneElse() throws Exception {
        String controller = controllerToken();
        Incident incident = incident("WithdrawCo", IncidentStatus.NEW, IncidentPriority.HIGH);
        User first = technician("withdrawn", TechnicianStatus.AVAILABLE);
        String phone = "token-" + UUID.randomUUID();
        registerDevice(tokenFor(first), phone);
        UUID dispatchId = dispatch(controller, incident, "ASSIGN", first);
        UUID jobId = accept(first, dispatchId);
        clearInvocations(sender);

        withdraw(controller, jobId, "{\"reason\":\"Needs a fibre specialist\",\"reassign\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.job.status").value("CANCELLED"));

        assertThat(incidents.findById(incident.getId()).orElseThrow().getStatus()).isEqualTo(IncidentStatus.NEW);
        assertThat(dispatches.findById(dispatchId).orElseThrow().getStatus()).isEqualTo(DispatchStatus.WITHDRAWN);
        assertThat(technicianProfiles.findById(first.getId()).orElseThrow().getStatus())
                .isEqualTo(TechnicianStatus.AVAILABLE);

        alerts(tokenFor(first))
                .andExpect(jsonPath("$.unread").value(1))
                .andExpect(jsonPath("$.alerts[0].type").value("JOB_REASSIGNED"))
                .andExpect(jsonPath("$.alerts[0].jobId").value(jobId.toString()))
                .andExpect(jsonPath("$.alerts[0].body", containsString("Reason: Needs a fibre specialist")));
        ArgumentCaptor<PushSender.PushMessage> message = ArgumentCaptor.forClass(PushSender.PushMessage.class);
        verify(sender).send(eq(phone), message.capture());
        assertThat(message.getValue().title()).isEqualTo("Job reassigned");
        assertThat(message.getValue().url()).isEqualTo("/jobs/" + jobId);

        mvc.perform(get("/v1/controller/incidents/{id}/events", incident.getId())
                        .header("Authorization", "Bearer " + controller))
                .andExpect(jsonPath("$[*].summary", hasItem(containsString(
                        "to send to someone else: Needs a fibre specialist"))));

        // Done once; and the incident can go straight out to someone else.
        withdraw(controller, jobId, "{\"reason\":\"Again\",\"reassign\":false}").andExpect(status().isConflict());
        User second = technician("second", TechnicianStatus.AVAILABLE);
        accept(second, dispatch(controller, incident, "ASSIGN", second));

        // The first technician still sees the job, finished, without the customer's details.
        mvc.perform(get("/v1/technician/jobs/{id}", jobId).header("Authorization", "Bearer " + tokenFor(first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.job.status").value("CANCELLED"))
                .andExpect(jsonPath("$.detail.contactPhone").doesNotExist());
    }

    @Test
    void aJobNeedsAReasonToBeTakenOffAndCannotBeOnceReported() throws Exception {
        String controller = controllerToken();
        User technician = technician("reported", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(controller,
                incident("ReasonCo", IncidentStatus.NEW, IncidentPriority.LOW), "ASSIGN", technician));

        withdraw(controller, jobId, "{\"reason\":\"  \",\"reassign\":false}").andExpect(status().isBadRequest());

        workToCompleteWithPhotos(tokenFor(technician), jobId);
        mvc.perform(post("/v1/technician/jobs/{id}/submit", jobId)
                        .header("Authorization", "Bearer " + tokenFor(technician))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signed("""
                                {"resolutionNotes":"Done.","rootCause":"Loose cable.","labourHours":1,"parts":[]}""")))
                .andExpect(status().isOk());
        withdraw(controller, jobId, "{\"reason\":\"Too late\",\"reassign\":false}").andExpect(status().isConflict());
    }

    @Test
    void aNoteAndASiteChangeReachTheTechnicianAndCanBeMarkedRead() throws Exception {
        String controller = controllerToken();
        Incident incident = incident("NoteCo", IncidentStatus.NEW, IncidentPriority.MEDIUM);
        User technician = technician("noted", TechnicianStatus.AVAILABLE);
        UUID jobId = accept(technician, dispatch(controller, incident, "ASSIGN", technician));
        String token = tokenFor(technician);

        note(controller, jobId, "{\"message\":\"Gate code changed to 4471.\"}").andExpect(status().isNoContent());
        note(controller, jobId, "{\"message\":\"   \"}").andExpect(status().isBadRequest());
        mvc.perform(put("/v1/controller/incidents/{id}/site-notes", incident.getId())
                        .header("Authorization", "Bearer " + controller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accessNotes\":\"Use the back gate.\"}"))
                .andExpect(status().isOk());

        String body = alerts(token)
                .andExpect(jsonPath("$.unread").value(2))
                .andExpect(jsonPath("$.alerts[0].type").value("JOB_CHANGED"))
                .andExpect(jsonPath("$.alerts[1].type").value("CONTROLLER_NOTE"))
                .andExpect(jsonPath("$.alerts[1].title", containsString("Note from")))
                .andExpect(jsonPath("$.alerts[1].body", containsString("Gate code changed to 4471.")))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(get("/v1/controller/incidents/{id}/events", incident.getId())
                        .header("Authorization", "Bearer " + controller))
                .andExpect(jsonPath("$[*].type", hasItem("TECHNICIAN_NOTE_SENT")));

        // Someone else can't mark them read; the technician can, one or all.
        String alertId = JsonPath.read(body, "$.alerts[1].id");
        User other = technician("nosy", TechnicianStatus.AVAILABLE);
        mvc.perform(post("/v1/technician/alerts/{id}/read", alertId).header("Authorization", "Bearer " + tokenFor(other)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(0));
        alerts(token).andExpect(jsonPath("$.unread").value(2));
        mvc.perform(post("/v1/technician/alerts/{id}/read", alertId).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.unread").value(1))
                .andExpect(jsonPath("$.alerts[1].read").value(true));
        mvc.perform(post("/v1/technician/alerts/read").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.unread").value(0));

        // No notes once the technician is off the job.
        withdraw(controller, jobId, "{\"reason\":\"Client cancelled\",\"reassign\":false}").andExpect(status().isOk());
        note(controller, jobId, "{\"message\":\"Still there?\"}").andExpect(status().isConflict());
        alerts(token).andExpect(jsonPath("$.alerts[0].type").value("JOB_CANCELLED"));
    }

    // --- #92 ----------------------------------------------------------------------------------

    @Test
    void aTechnicianUploadsAndRenewsACertificationAndOnlyTheyCanOpenIt() throws Exception {
        User technician = technician("certified", TechnicianStatus.AVAILABLE);
        String token = tokenFor(technician);
        LocalDate soon = LocalDate.now(ZONE).plusDays(20);

        String body = upload(token, "CERTIFICATE", "Hikvision installer", "Hikvision", soon, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.source").value("UPLOADED"))
                .andExpect(jsonPath("$.manufacturer").value("Hikvision"))
                .andExpect(jsonPath("$.state").value("EXPIRING"))
                .andExpect(jsonPath("$.daysLeft").value(20))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");

        mvc.perform(get("/v1/technician/documents/UPLOADED/{id}/file", id).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().bytes(TestFiles.pdf()));
        mvc.perform(get("/v1/technician/documents/UPLOADED/{id}/file", id)
                        .header("Authorization", "Bearer " + tokenFor(technician("other", TechnicianStatus.AVAILABLE))))
                .andExpect(status().isNotFound());

        mvc.perform(get("/v1/controller/technician-documents/expiring")
                        .header("Authorization", "Bearer " + controllerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].documentId", hasItem(id)));
        mvc.perform(get("/v1/admin/technician-documents/expiring")
                        .header("Authorization", "Bearer " + managerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].documentId", hasItem(id)));

        // The renewal replaces it: only the new one is listed, and it can't be renewed twice.
        String renewed = JsonPath.read(upload(token, "CERTIFICATE", "Hikvision installer", "Hikvision",
                        LocalDate.now(ZONE).plusYears(2), id)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.state").value("VALID"))
                .andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(get("/v1/technician/documents").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$[*].id", hasItem(renewed)))
                .andExpect(jsonPath("$[*].id", not(hasItem(id))));
        upload(token, "CERTIFICATE", "Again", null, null, id).andExpect(status().isConflict());
        mvc.perform(get("/v1/controller/technician-documents/expiring")
                        .header("Authorization", "Bearer " + controllerToken()))
                .andExpect(jsonPath("$[*].documentId", not(hasItem(id))));
    }

    @Test
    void anUploadIsCheckedLikeAnApplicationsDocuments() throws Exception {
        String token = tokenFor(technician("careless", TechnicianStatus.AVAILABLE));

        upload(token, "CERTIFICATE", "Old cert", null, LocalDate.now(ZONE).minusDays(1), null)
                .andExpect(status().isBadRequest());
        upload(token, "QUALIFICATION", "Diploma", null, null, null).andExpect(status().isBadRequest());
        upload(token, "CERTIFICATE", "  ", null, null, null).andExpect(status().isBadRequest());
        mvc.perform(multipart("/v1/technician/documents")
                        .file(new MockMultipartFile("file", "cert.pdf", "application/pdf", "not a pdf at all".getBytes()))
                        .param("kind", "CERTIFICATE")
                        .param("title", "Fake")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aTechnicianCannotFillTheStorage() throws Exception {
        User technician = technician("hoarder", TechnicianStatus.AVAILABLE);
        String token = tokenFor(technician);
        String first = JsonPath.read(upload(token, "CERTIFICATE", "First", null, null, null)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
        fill(technician, 49);

        // Full: nothing new, but a renewal of one they have still goes through.
        upload(token, "CERTIFICATE", "One more", null, null, null).andExpect(status().isConflict());
        upload(token, "CERTIFICATE", "First", null, null, first).andExpect(status().isCreated());
    }

    @Test
    void uploadsAreLimitedByTheDayEvenWhenManyArriveAtOnce() throws Exception {
        User technician = technician("eager", TechnicianStatus.AVAILABLE);
        String token = tokenFor(technician);

        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(8)) {
            var results = pool.invokeAll(java.util.Collections.nCopies(26,
                    (java.util.concurrent.Callable<Integer>) () ->
                            upload(token, "CERTIFICATE", "Burst", null, null, null)
                                    .andReturn().getResponse().getStatus()));
            int stored = 0;
            for (var result : results) {
                assertThat(result.get()).isIn(201, 429);
                stored += result.get() == 201 ? 1 : 0;
            }
            assertThat(stored).isEqualTo(20);
        }
        assertThat(documents.findByTechnicianIdOrderByCreatedAtDesc(technician.getId())).hasSize(20);
    }

    @Test
    void remindersGoOutThirtyAndSevenDaysBeforeExpiryAndOnlyOnce() throws Exception {
        User technician = technician("reminded", TechnicianStatus.AVAILABLE);
        String token = tokenFor(technician);
        String id = JsonPath.read(upload(token, "ID_DOCUMENT", "Driver's licence", null,
                        LocalDate.now(ZONE).plusDays(25), null)
                .andReturn().getResponse().getContentAsString(), "$.id");

        documentService.remind();
        documentService.remind();
        verify(notifications, times(1)).sendDocumentExpiring(
                any(User.class), eq("Driver's licence"), any(LocalDate.class), eq(25L));
        alerts(token)
                .andExpect(jsonPath("$.alerts[0].type").value("DOCUMENT_EXPIRING"))
                .andExpect(jsonPath("$.alerts[0].documentId").value(id))
                .andExpect(jsonPath("$.alerts[0].title").value("Driver's licence expires in 25 days"));

        // A week out, the last one; then nothing more.
        TechnicianDocument document = documents.findById(UUID.fromString(id)).orElseThrow();
        document.setExpiresOn(LocalDate.now(ZONE).plusDays(5));
        documents.save(document);
        documentService.remind();
        documentService.remind();
        verify(notifications, times(1)).sendDocumentExpiring(
                any(User.class), eq("Driver's licence"), any(LocalDate.class), eq(5L));
        verify(notifications, times(2)).sendDocumentExpiring(
                argThatIs(technician), eq("Driver's licence"), any(LocalDate.class), anyLong());
    }

    @Test
    void aDocumentFarFromExpiryGetsNoReminder() throws Exception {
        User technician = technician("valid", TechnicianStatus.AVAILABLE);
        upload(tokenFor(technician), "CERTIFICATE", "Cisco CCNA", "Cisco", LocalDate.now(ZONE).plusDays(90), null)
                .andExpect(status().isCreated());

        documentService.remind();

        verify(notifications, never()).sendDocumentExpiring(
                argThatIs(technician), anyString(), any(LocalDate.class), anyLong());
    }

    /** Documents from before today, so they count towards the total and not towards the day. */
    private void fill(User technician, int count) {
        for (int i = 0; i < count; i++) {
            TechnicianDocument document = new TechnicianDocument();
            document.setTechnicianId(technician.getId());
            document.setKind(silver.solutions.techconnect.entity.DocumentKind.CERTIFICATE);
            document.setTitle("Cert " + i);
            document.setOriginalFilename("cert.pdf");
            document.setContentType("application/pdf");
            document.setSizeBytes(1L);
            document.setSha256("0".repeat(64));
            document.setStorageKey("technicians/" + UUID.randomUUID());
            UUID id = documents.save(document).getId();
            transaction.executeWithoutResult(saved -> jdbc.update(
                    "update technician_documents set created_at = now() - interval '3 days' where id = ?", id));
        }
    }

    // --- helpers --------------------------------------------------------------------------------

    private static User argThatIs(User technician) {
        return org.mockito.ArgumentMatchers.argThat(u -> u != null && technician.getId().equals(u.getId()));
    }

    private ResultActions upload(String token, String kind, String title, String manufacturer,
            LocalDate expiresOn, String replacesId) throws Exception {
        var request = multipart("/v1/technician/documents")
                .file(new MockMultipartFile("file", "cert.pdf", "application/pdf", TestFiles.pdf()))
                .param("kind", kind)
                .param("title", title)
                .header("Authorization", "Bearer " + token);
        if (manufacturer != null) {
            request.param("manufacturer", manufacturer);
        }
        if (expiresOn != null) {
            request.param("expiresOn", expiresOn.toString());
        }
        if (replacesId != null) {
            request.param("replacesId", replacesId);
        }
        return mvc.perform(request);
    }

    private ResultActions alerts(String token) throws Exception {
        return mvc.perform(get("/v1/technician/alerts").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    /** The photos are evidence of what was done before the job moved on. */
    @Test
    void aTechnicianCannotDeletePhotosOnceTheJobIsTakenOffThem() throws Exception {
        String controller = controllerToken();
        Incident incident = incident("EvidenceCo", IncidentStatus.NEW, IncidentPriority.HIGH);
        User technician = technician("evidence", TechnicianStatus.AVAILABLE);
        String token = tokenFor(technician);
        UUID jobId = accept(technician, dispatch(controller, incident, "ASSIGN", technician));
        step(token, jobId, "ON_SITE");
        String body = photo(token, jobId, "BEFORE").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String photoId = com.jayway.jsonpath.JsonPath.read(body, "$.detail.photos[0].id");
        withdraw(controller, jobId, "{\"reason\":\"Other work\",\"reassign\":true}").andExpect(status().isOk());

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/v1/technician/jobs/{id}/photos/{photoId}", jobId, photoId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict());
    }

    private ResultActions withdraw(String controller, UUID jobId, String body) throws Exception {
        return mvc.perform(post("/v1/controller/jobs/{id}/withdraw", jobId)
                .header("Authorization", "Bearer " + controller)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions note(String controller, UUID jobId, String body) throws Exception {
        return mvc.perform(post("/v1/controller/jobs/{id}/notes", jobId)
                .header("Authorization", "Bearer " + controller)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private void registerDevice(String bearer, String token) throws Exception {
        mvc.perform(put("/v1/technician/push/devices")
                        .header("Authorization", "Bearer " + bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\",\"platform\":\"WEB\"}".formatted(token)))
                .andExpect(status().isNoContent());
    }

    private UUID accept(User technician, UUID dispatchId) throws Exception {
        return UUID.fromString(JsonPath.read(mvc.perform(
                        post("/v1/technician/dispatches/{id}/accept", dispatchId)
                                .header("Authorization", "Bearer " + tokenFor(technician)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.jobId"));
    }

    private String managerToken() throws Exception {
        User manager = new User();
        manager.setEmail(unique("manager"));
        manager.setName("Test Manager");
        manager.setRole(UserRole.MANAGER);
        manager.setStatus(UserStatus.ACTIVE);
        manager.setPasswordHash(passwordEncoder.encode(PASSWORD));
        users.save(manager);
        return tokenFor(manager);
    }
}
