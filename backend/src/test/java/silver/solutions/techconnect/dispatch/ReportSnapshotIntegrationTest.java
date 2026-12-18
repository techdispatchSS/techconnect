package silver.solutions.techconnect.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.util.ClassUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import silver.solutions.techconnect.dto.response.controller.ReportResponse;
import silver.solutions.techconnect.repository.IncidentRepository;
import silver.solutions.techconnect.service.ReportService;

/** Reports while the work they describe is still moving, and larger than one batch. */
@Import(ReportSnapshotIntegrationTest.AfterCreatedHook.class)
class ReportSnapshotIntegrationTest extends AbstractDispatchIntegrationTest {

    @Autowired ReportService reports;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    /** Runs once, straight after the report's first query, to change the data under it. */
    static volatile Runnable afterCreated;

    @TestConfiguration
    static class AfterCreatedHook {
        @Bean
        static BeanPostProcessor runHookAfterReportCreated() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String name) {
                    if (!(bean instanceof IncidentRepository)) {
                        return bean;
                    }
                    return Proxy.newProxyInstance(bean.getClass().getClassLoader(),
                            ClassUtils.getAllInterfaces(bean), (proxy, method, args) -> {
                                Object result;
                                try {
                                    result = method.invoke(bean, args);
                                } catch (InvocationTargetException e) {
                                    throw e.getCause();
                                }
                                Runnable hook = afterCreated;
                                if (hook != null && method.getName().equals("reportCreated")) {
                                    afterCreated = null;
                                    hook.run();
                                }
                                return result;
                            });
                }
            };
        }
    }

    /** Days no other test uses, so the figures are exactly ours. */
    private static ReportService.Range day(String day) {
        return ReportService.range(LocalDate.parse(day), LocalDate.parse(day), "UTC");
    }

    @Test
    void anIncidentClosedWhileTheReportRunsIsOpenInAllOfIt() {
        Instant logged = Instant.parse("2001-03-05T08:00:00Z");
        insert("SnapshotCo", logged, 1);

        afterCreated = () -> separately(() -> jdbc.update(
                "update incidents set status = 'CLOSED', closed_at = ? where client_name = 'SnapshotCo 1'",
                Timestamp.from(logged.plusSeconds(3600))));

        ReportResponse during = reports.summary(day("2001-03-05"));
        assertThat(afterCreated).as("the incident was closed part-way through").isNull();
        assertThat(during.incidents().created()).isEqualTo(1);
        assertThat(during.incidents().closed()).isZero();

        ReportResponse after = reports.summary(day("2001-03-05"));
        assertThat(after.incidents().closed()).isEqualTo(1);
        assertThat(after.daily().getFirst().closed()).isEqualTo(1);
    }

    @Test
    void theExportHasEveryIncidentOnceInTheOrderTheyWereLogged() {
        insert("BatchCo", Instant.parse("2001-04-05T08:00:00Z"), 1203);

        String[] lines = new String(reports.incidentsCsv(day("2001-04-05")), StandardCharsets.UTF_8).split("\r\n");

        assertThat(lines).hasSize(1204);
        for (int n = 1; n <= 1203; n++) {
            assertThat(lines[n]).contains(",BatchCo " + n + ",");
        }
    }

    private void insert(String client, Instant from, int count) {
        separately(() -> {
            for (int n = 1; n <= count; n++) {
                jdbc.update("""
                        insert into incidents (id, client_name, status, priority, created_at, updated_at)
                        values (?, ?, 'NEW', 'LOW', ?, ?)
                        """, UUID.randomUUID(), client + " " + n,
                        Timestamp.from(from.plusSeconds(n)), Timestamp.from(from));
            }
        });
    }

    private void separately(Runnable work) {
        TransactionTemplate own = new TransactionTemplate(transactions);
        own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        own.executeWithoutResult(status -> work.run());
    }
}
