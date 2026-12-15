package silver.solutions.techconnect.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import silver.solutions.techconnect.config.TechConnectProperties;

class AuthThrottleTest {

    private final AuthThrottle throttle =
            new AuthThrottle(3, Duration.ofMinutes(15), 2, Clock.systemUTC());

    private int post(String path, String forwardedFor) throws Exception {
        var properties = new TechConnectProperties(null, null, null, null, null, null, null,
                new TechConnectProperties.Security(1), null, null);
        var request = new MockHttpServletRequest("POST", path);
        request.setRemoteAddr("10.0.0.1");
        request.addHeader("X-Forwarded-For", forwardedFor);
        var response = new MockHttpServletResponse();
        new AuthThrottleFilter(throttle, properties).doFilter(request, response, new MockFilterChain());
        if (response.getStatus() == 429) {
            assertThat(response.getHeader("Retry-After")).isNotNull();
        }
        return response.getStatus();
    }

    @Test
    void stopsOneAddressAcrossAllTheSignInEndpointsAndLeavesOthersAlone() throws Exception {
        assertThat(post("/v1/auth/login", "1.1.1.1")).isEqualTo(200);
        assertThat(post("/v1/auth/reset-password", "1.1.1.1")).isEqualTo(200);
        assertThat(post("/v1/auth/login", "1.1.1.1")).isEqualTo(200);
        assertThat(post("/v1/auth/login", "1.1.1.1")).isEqualTo(429);
        // Adding a forged address in front of the one the proxy wrote makes no difference.
        assertThat(post("/v1/auth/login", "9.9.9.9, 1.1.1.1")).isEqualTo(429);

        assertThat(post("/v1/auth/login", "2.2.2.2")).isEqualTo(200);
        // Not a sign-in: someone already signed in carries on working.
        assertThat(post("/v1/auth/change-password", "1.1.1.1")).isEqualTo(200);
    }

    @Test
    void anEncodedSpellingOfTheAddressCountsTheSame() throws Exception {
        assertThat(post("/v1/auth/%6Cogin", "3.3.3.3")).isEqualTo(200);
        assertThat(post("/v1/%61uth/login", "3.3.3.3")).isEqualTo(200);
        assertThat(post("/v1/auth/login", "3.3.3.3")).isEqualTo(200);
        assertThat(post("/v1/auth/%6Cogin", "3.3.3.3")).isEqualTo(429);
    }

    @Test
    void limitsGuessesAtASignedInUsersCurrentPassword() {
        UUID user = UUID.randomUUID();
        for (int i = 0; i < 10; i++) {
            assertThat(throttle.mayTryCurrentPassword(user)).isTrue();
        }
        assertThat(throttle.mayTryCurrentPassword(user)).isFalse();
        assertThat(throttle.mayTryCurrentPassword(UUID.randomUUID())).isTrue();
    }

    @Test
    void limitsResetEmailsPerMailboxHoweverItIsTyped() {
        assertThat(throttle.mayEmailReset("sam@example.test")).isTrue();
        assertThat(throttle.mayEmailReset(" SAM@example.test ")).isTrue();
        assertThat(throttle.mayEmailReset("sam@example.test")).isFalse();
        assertThat(throttle.mayEmailReset("other@example.test")).isTrue();
    }
}
