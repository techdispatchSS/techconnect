package silver.solutions.techconnect.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import silver.solutions.techconnect.entity.TechnicianStatus;
import silver.solutions.techconnect.entity.TokenPurpose;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.service.ActivationTokenService;

/** Sign-in and reset links when the requests all arrive at the same moment. */
class SignInRaceIntegrationTest extends AbstractDispatchIntegrationTest {

    @Autowired ActivationTokenService activationTokens;

    /** More than the connection pool holds, which is what used to freeze the whole app. */
    private static final int AT_ONCE = 30;

    @Test
    void wrongPasswordsAllAtOnceStillLockTheAccountAndNothingFails() throws Exception {
        User user = technician("race-login", TechnicianStatus.AVAILABLE);

        List<Integer> statuses = together(i -> login(user, "wrong-password-" + i));

        assertThat(statuses).hasSize(AT_ONCE).containsOnly(401);
        assertThat(users.findById(user.getId()).orElseThrow().getFailedLoginAttempts())
                .isEqualTo(AT_ONCE);
        assertThat(login(user, PASSWORD)).isEqualTo(401);
    }

    @Test
    void aResetLinkSentManyTimesAtOnceWorksOnce() throws Exception {
        User user = technician("race-reset", TechnicianStatus.AVAILABLE);
        String token = activationTokens.issue(user.getId(), TokenPurpose.PASSWORD_RESET);

        List<Integer> statuses = together(i -> send("/v1/auth/reset-password", """
                {"token":"%s","password":"brand-new-password-%d"}""".formatted(token, i)));

        assertThat(statuses).filteredOn(status -> status == 204).hasSize(1);
        assertThat(statuses).filteredOn(status -> status == 400).hasSize(AT_ONCE - 1);
    }

    /** The link has to survive a refused password, or the person is locked out by a bad choice. */
    @Test
    void aWellKnownPasswordIsRefusedAndTheLinkStillWorks() throws Exception {
        User user = technician("weak", TechnicianStatus.AVAILABLE);
        String token = activationTokens.issue(user.getId(), TokenPurpose.PASSWORD_RESET);
        String reset = "{\"token\":\"" + token + "\",\"password\":\"%s\"}";

        assertThat(send("/v1/auth/reset-password", reset.formatted("password1234"))).isEqualTo(422);
        assertThat(login(user, PASSWORD)).isEqualTo(200);

        assertThat(send("/v1/auth/reset-password", reset.formatted("kettle-orbit-violin"))).isEqualTo(204);
        String session = tokenFor(user.getEmail(), "kettle-orbit-violin");
        assertThat(mvc.perform(post("/v1/auth/change-password")
                        .header("Authorization", "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"kettle-orbit-violin","newPassword":"Summer2026!!"}"""))
                .andReturn().getResponse().getStatus()).isEqualTo(422);
        assertThat(login(user, "kettle-orbit-violin")).isEqualTo(200);
    }

    @Test
    void aHugePageNumberIsAnEmptyPageAndUnstorableTextIsRefused() throws Exception {
        String token = controllerToken();

        assertThat(mvc.perform(get("/v1/controller/incidents")
                        .param("page", String.valueOf(Integer.MAX_VALUE))
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get("/v1/controller/incidents")
                        .param("q", "a\0b")
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(put("/v1/auth/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"a\\u0000b\"}")
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    private int login(User user, String password) throws Exception {
        return send("/v1/auth/login", """
                {"email":"%s","password":"%s"}""".formatted(user.getEmail(), password));
    }

    private int send(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getStatus();
    }

    private interface Attempt {
        int run(int number) throws Exception;
    }

    private static List<Integer> together(Attempt attempt) throws Exception {
        try (var pool = Executors.newFixedThreadPool(AT_ONCE)) {
            List<Callable<Integer>> calls = IntStream.range(0, AT_ONCE)
                    .<Callable<Integer>>mapToObj(i -> () -> attempt.run(i))
                    .toList();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> done : pool.invokeAll(calls)) {
                statuses.add(done.get());
            }
            return statuses;
        }
    }
}
