package silver.solutions.techconnect.integration.routes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import silver.solutions.techconnect.entity.DistanceSource;

class RouteEstimatorTest {

    private static final BigDecimal JHB_LAT = new BigDecimal("-26.2041");
    private static final BigDecimal JHB_LNG = new BigDecimal("28.0473");
    private static final BigDecimal SANDTON_LAT = new BigDecimal("-26.1076");
    private static final BigDecimal SANDTON_LNG = new BigDecimal("28.0567");

    @Test
    void withAGoogleKeyItAsksForTheDrivingRoute() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer google = MockRestServiceServer.bindTo(builder).build();
        google.expect(requestTo(RouteEstimator.COMPUTE_ROUTES))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Goog-Api-Key", "test-key"))
                .andExpect(header("X-Goog-FieldMask", "routes.distanceMeters,routes.duration"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"TRAFFIC_UNAWARE\"")))
                .andRespond(withSuccess("""
                        {"routes":[{"distanceMeters":14260,"duration":"1265s"}]}""",
                        MediaType.APPLICATION_JSON));

        RouteEstimator.Estimate estimate = new RouteEstimator(new RoutesProperties("test-key"), builder)
                .estimate(JHB_LAT, JHB_LNG, SANDTON_LAT, SANDTON_LNG);

        assertThat(estimate.source()).isEqualTo(DistanceSource.ROAD);
        assertThat(estimate.distanceKm()).isEqualByComparingTo("14.3");
        assertThat(estimate.driveMinutes()).isEqualTo(21);
        google.verify();
    }

    @Test
    void whenGoogleFailsItFallsBackToAStraightLine() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer google = MockRestServiceServer.bindTo(builder).build();
        google.expect(requestTo(RouteEstimator.COMPUTE_ROUTES)).andRespond(withServerError());

        RouteEstimator.Estimate estimate = new RouteEstimator(new RoutesProperties("test-key"), builder)
                .estimate(JHB_LAT, JHB_LNG, SANDTON_LAT, SANDTON_LNG);

        assertThat(estimate.source()).isEqualTo(DistanceSource.STRAIGHT_LINE);
        assertThat(estimate.distanceKm().doubleValue()).isBetween(10.5, 11.1);
        assertThat(estimate.driveMinutes()).isNull();
    }

    @Test
    void withNoKeyItNeverCallsGoogle() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer google = MockRestServiceServer.bindTo(builder).build();

        RouteEstimator.Estimate estimate = new RouteEstimator(new RoutesProperties(""), builder)
                .estimate(JHB_LAT, JHB_LNG, SANDTON_LAT, SANDTON_LNG);

        assertThat(estimate.source()).isEqualTo(DistanceSource.STRAIGHT_LINE);
        google.verify();
    }

    @Test
    void anUnknownEndGivesNoDistance() {
        assertThat(new RouteEstimator(new RoutesProperties(""))
                .estimate(null, JHB_LNG, SANDTON_LAT, SANDTON_LNG)).isNull();
    }

    @Test
    void readsGoogleDurations() {
        assertThat(RouteEstimator.minutes("90s")).isEqualTo(2);
        assertThat(RouteEstimator.minutes("0s")).isZero();
        assertThat(RouteEstimator.minutes("soon")).isNull();
        assertThat(RouteEstimator.minutes(null)).isNull();
    }
}
