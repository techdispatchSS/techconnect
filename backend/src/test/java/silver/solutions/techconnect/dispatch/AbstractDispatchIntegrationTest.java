package silver.solutions.techconnect.dispatch;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import silver.solutions.techconnect.AbstractPostgresIntegrationTest;
import silver.solutions.techconnect.application.InMemoryDocumentStorage;
import silver.solutions.techconnect.application.TestFiles;
import silver.solutions.techconnect.entity.Incident;
import silver.solutions.techconnect.entity.IncidentPriority;
import silver.solutions.techconnect.entity.IncidentStatus;
import silver.solutions.techconnect.entity.TechnicianProfile;
import silver.solutions.techconnect.entity.TechnicianStatus;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.entity.UserRole;
import silver.solutions.techconnect.entity.UserStatus;
import silver.solutions.techconnect.repository.DispatchRepository;
import silver.solutions.techconnect.repository.DispatchResponseRepository;
import silver.solutions.techconnect.repository.IncidentRepository;
import silver.solutions.techconnect.repository.TechnicianProfileRepository;
import silver.solutions.techconnect.repository.UserRepository;
import silver.solutions.techconnect.service.NotificationService;

/**
 * Fixtures shared by the controller-dashboard integration tests. Tests built on this are not
 * {@code @Transactional} (they share one Postgres with every other class), so anything they
 * assert on must be created by the test itself rather than assumed to be absent.
 */
@AutoConfigureMockMvc
@Import(AbstractDispatchIntegrationTest.ProofStorage.class)
abstract class AbstractDispatchIntegrationTest extends AbstractPostgresIntegrationTest {

    /** Job photos and signatures go to memory, not S3 (S3 has its own integration test). */
    @TestConfiguration
    static class ProofStorage {
        @Bean
        @Primary
        InMemoryDocumentStorage jobProofStorage() {
            return new InMemoryDocumentStorage();
        }
    }

    /** A real PNG, base64, as a phone's signature pad would send it. */
    static final String SIGNATURE = "data:image/png;base64,"
            + Base64.getEncoder().encodeToString(TestFiles.png());

    /** A report body with the customer's signed sign-off added to it. */
    static String signed(String report) {
        String body = report.strip();
        return body.substring(0, body.length() - 1)
                + ",\"signOff\":{\"customerName\":\"Thandi Mokoena\",\"signaturePng\":\"" + SIGNATURE + "\"}}";
    }

    static final String PASSWORD = "SharedPassw0rd!23";

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired IncidentRepository incidents;
    @Autowired TechnicianProfileRepository technicianProfiles;
    @Autowired DispatchRepository dispatches;
    @Autowired DispatchResponseRepository dispatchResponses;
    @Autowired PasswordEncoder passwordEncoder;

    /** Mail is a side effect these tests assert on, not something to actually send. */
    @MockitoBean NotificationService notifications;

    static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@techconnect.test";
    }

    Incident incident(String clientName, IncidentStatus status, IncidentPriority priority) {
        return incident(clientName, status, priority, Instant.now().plusSeconds(14_400));
    }

    Incident incident(
            String clientName, IncidentStatus status, IncidentPriority priority, Instant slaDueAt) {
        Incident incident = new Incident();
        incident.setClientName(clientName);
        incident.setSiteAddress(clientName + " Office");
        incident.setPriority(priority);
        incident.setStatus(status);
        incident.setSla("4 hrs");
        incident.setSlaDueAt(slaDueAt);
        return incidents.save(incident);
    }

    User technician(String prefix, TechnicianStatus availability) {
        return technician(prefix, availability, UserStatus.ACTIVE);
    }

    User technician(String prefix, TechnicianStatus availability, UserStatus accountStatus) {
        User user = new User();
        user.setEmail(unique(prefix));
        user.setName("Test Technician " + prefix);
        user.setRole(UserRole.TECHNICIAN);
        user.setStatus(accountStatus);
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user = users.save(user);

        TechnicianProfile profile = TechnicianProfile.forUser(user.getId());
        profile.setStatus(availability);
        profile.setLastLatitude(new BigDecimal("-26.107600"));
        profile.setLastLongitude(new BigDecimal("28.056700"));
        technicianProfiles.save(profile);
        return user;
    }

    String controllerToken() throws Exception {
        User controller = new User();
        controller.setEmail(unique("controller"));
        controller.setName("Test Controller");
        controller.setRole(UserRole.CONTROLLER);
        controller.setStatus(UserStatus.ACTIVE);
        controller.setPasswordHash(passwordEncoder.encode(PASSWORD));
        users.save(controller);
        return tokenFor(controller.getEmail());
    }

    String tokenFor(User user) throws Exception {
        return tokenFor(user.getEmail());
    }

    private String tokenFor(String email) throws Exception {
        return tokenFor(email, PASSWORD);
    }

    String tokenFor(String email, String password) throws Exception {
        String body = mvc.perform(post("/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}""".formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    /** Uploads a job photo as the technician. */
    ResultActions photo(String token, UUID jobId, String phase) throws Exception {
        return mvc.perform(multipart("/v1/technician/jobs/{id}/photos", jobId)
                .file(new MockMultipartFile("file", "site.jpg", "image/jpeg", TestFiles.jpeg()))
                .param("phase", phase)
                .header("Authorization", "Bearer " + token));
    }

    /** Moves an accepted job to complete, taking two before and two after photos on the way. */
    void workToCompleteWithPhotos(String token, UUID jobId) throws Exception {
        step(token, jobId, "ON_SITE");
        photo(token, jobId, "BEFORE").andExpect(status().isOk());
        photo(token, jobId, "BEFORE").andExpect(status().isOk());
        step(token, jobId, "WORK_STARTED");
        step(token, jobId, "COMPLETE");
        photo(token, jobId, "AFTER").andExpect(status().isOk());
        photo(token, jobId, "AFTER").andExpect(status().isOk());
    }

    void step(String token, UUID jobId, String status) throws Exception {
        mvc.perform(put("/v1/technician/jobs/{id}/status", jobId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"%s\"}".formatted(status)))
                .andExpect(status().isOk());
    }

    /** Creates a dispatch as the Controller and returns its id. */
    UUID dispatch(String controllerToken, Incident incident, String type, User... invited)
            throws Exception {
        StringBuilder ids = new StringBuilder();
        for (User technician : invited) {
            ids.append(ids.isEmpty() ? "" : ",").append('"').append(technician.getId()).append('"');
        }
        String body = mvc.perform(post("/v1/controller/dispatches")
                        .header("Authorization", "Bearer " + controllerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"incidentId":"%s","dispatchType":"%s","technicianIds":[%s]}
                                """.formatted(incident.getId(), type, ids)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }
}
