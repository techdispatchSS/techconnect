package silver.solutions.techconnect.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import silver.solutions.techconnect.entity.TechnicianStatus;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.entity.UserRole;
import silver.solutions.techconnect.entity.UserStatus;

/**
 * Calls every endpoint the app has with every role that shouldn't reach it, and with no sign-in.
 * The list comes from the app itself, so a new endpoint is covered without being added here; one
 * that is meant to be open, or that sits outside the three role areas, has to be named below.
 */
class EndpointAccessIntegrationTest extends AbstractDispatchIntegrationTest {

    private static final Map<String, UserRole> AREAS = Map.of(
            "/v1/admin/", UserRole.MANAGER,
            "/v1/controller/", UserRole.CONTROLLER,
            "/v1/technician/", UserRole.TECHNICIAN);

    private static final Set<String> PUBLIC = Set.of(
            "POST /v1/auth/login",
            "POST /v1/auth/activate",
            "POST /v1/auth/forgot-password",
            "POST /v1/auth/reset-password",
            "POST /v1/applications");

    private static final Set<String> ANY_SIGNED_IN = Set.of(
            "GET /v1/auth/me",
            "PUT /v1/auth/me",
            "PUT /v1/auth/me/time-zone",
            "POST /v1/auth/change-password");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    @Test
    void everyEndpointRefusesTheWrongRoleAndTheSignedOut() throws Exception {
        Map<UserRole, String> tokens = new LinkedHashMap<>();
        tokens.put(UserRole.CONTROLLER, controllerToken());
        tokens.put(UserRole.TECHNICIAN, tokenFor(technician("access", TechnicianStatus.AVAILABLE)));
        tokens.put(UserRole.MANAGER, managerToken());

        List<String> problems = new ArrayList<>();
        int checked = 0;
        for (String endpoint : endpoints()) {
            if (PUBLIC.contains(endpoint)) {
                continue;
            }
            expect(endpoint, null, 401, problems);
            checked++;
            if (ANY_SIGNED_IN.contains(endpoint)) {
                continue;
            }
            UserRole owner = AREAS.entrySet().stream()
                    .filter(area -> endpoint.split(" ")[1].startsWith(area.getKey()))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElse(null);
            if (owner == null) {
                problems.add(endpoint + " is in no role's area: name it in this test on purpose");
                continue;
            }
            for (var caller : tokens.entrySet()) {
                if (caller.getKey() != owner) {
                    expect(endpoint, caller.getValue(), 403, problems);
                }
            }
        }

        assertThat(problems).isEmpty();
        assertThat(checked).isGreaterThan(60);
    }

    private void expect(String endpoint, String token, int wanted, List<String> problems)
            throws Exception {
        String[] parts = endpoint.split(" ");
        var call = request(HttpMethod.valueOf(parts[0]),
                        parts[1].replaceAll("\\{[^}]+}", UUID.randomUUID().toString()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}");
        if (token != null) {
            call.header("Authorization", "Bearer " + token);
        }
        int status = mvc.perform(call).andReturn().getResponse().getStatus();
        if (status != wanted) {
            problems.add("%s answered %d, not %d, %s".formatted(
                    endpoint, status, wanted, token == null ? "signed out" : "to another role"));
        }
    }

    /** "METHOD /path" for each of our own endpoints. */
    private List<String> endpoints() {
        List<String> found = new ArrayList<>();
        mappings.getHandlerMethods().forEach((info, method) -> {
            if (!method.getBeanType().getPackageName().startsWith("silver.solutions")) {
                return;
            }
            for (String path : info.getPatternValues()) {
                for (RequestMethod verb : info.getMethodsCondition().getMethods()) {
                    found.add(verb + " " + path);
                }
            }
        });
        return found;
    }

    private String managerToken() throws Exception {
        User manager = new User();
        manager.setEmail(unique("manager"));
        manager.setName("Test Manager");
        manager.setRole(UserRole.MANAGER);
        manager.setStatus(UserStatus.ACTIVE);
        manager.setPasswordHash(passwordEncoder.encode(PASSWORD));
        return tokenFor(users.save(manager));
    }
}
