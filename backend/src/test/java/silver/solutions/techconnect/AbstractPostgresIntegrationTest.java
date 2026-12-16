package silver.solutions.techconnect;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Base for integration tests that need the real schema.
 *
 * <p>The container is {@code static} and never explicitly stopped so that all subclasses share
 * one database and one Flyway run, rather than paying container startup per test class.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Testcontainers
public abstract class AbstractPostgresIntegrationTest {

    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("techconnect")
                    .withUsername("techconnect")
                    .withPassword("techconnect");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);

        // Deterministic test config, independent of the developer's environment.
        registry.add("techconnect.jwt.secret",
                () -> "integration-test-signing-secret-at-least-32-bytes");
        registry.add("techconnect.app-base-url", () -> "http://localhost:4200");
        // Disabled so each test creates its own manager and the tests stay independent.
        registry.add("techconnect.bootstrap-admin.email", () -> "");
        // The dispatch-expiry sweep and Freshdesk poll are driven explicitly by the tests that
        // cover them; a live timer would race the fixtures.
        registry.add("techconnect.scheduling.enabled", () -> "false");
        // Never the real Freshdesk, whatever FRESHDESK_* the developer has set; updates are demo.
        registry.add("techconnect.freshdesk.domain", () -> "");
        registry.add("techconnect.freshdesk.push.mode", () -> "DEMO");
        // Never real Firebase either, whatever FIREBASE_* a developer's .env carries: job alerts
        // stay off unless a test turns them on.
        registry.add("techconnect.push.project-id", () -> "");
        registry.add("techconnect.push.service-account-json", () -> "");
        registry.add("techconnect.push.web.api-key", () -> "");
        // Every test signs in from the one address; AuthThrottleTest covers the limit itself.
        registry.add("techconnect.security.auth-requests-per-ip", () -> "1000000");
        // Uploads are not scanned; VirusScannerTest covers that.
        registry.add("techconnect.virus-scan.host", () -> "");
        // No control-room line unless a test sets one.
        registry.add("techconnect.control-room-phone", () -> "");
        // Never Google, whatever key the developer has set: travel distances are straight lines.
        registry.add("techconnect.routes.google-api-key", () -> "");
    }
}
