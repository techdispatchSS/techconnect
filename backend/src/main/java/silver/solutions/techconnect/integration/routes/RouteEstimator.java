package silver.solutions.techconnect.integration.routes;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import silver.solutions.techconnect.entity.DistanceSource;
import silver.solutions.techconnect.mapper.DispatchMapper;

/**
 * How far a technician travelled to a job. With a Google key configured this asks the Routes API
 * for the driving route (one request per job, on arrival: the "Compute Routes Essentials" SKU,
 * which has a monthly free allowance); without one, or when Google cannot be reached in time, it
 * falls back to the straight-line distance. Either way the result says which it is, so a
 * straight line is never passed off as a road distance.
 */
@Service
public class RouteEstimator {

    private static final Logger log = LoggerFactory.getLogger(RouteEstimator.class);

    static final String COMPUTE_ROUTES = "https://routes.googleapis.com/directions/v2:computeRoutes";

    /** A route, or a straight line ({@code driveMinutes} null). */
    public record Estimate(BigDecimal distanceKm, DistanceSource source, Integer driveMinutes) {}

    private final RoutesProperties properties;
    private final RestClient http;

    @Autowired
    public RouteEstimator(RoutesProperties properties) {
        this(properties, RestClient.builder().requestFactory(timeouts()));
    }

    RouteEstimator(RoutesProperties properties, RestClient.Builder builder) {
        this.properties = properties;
        this.http = builder.build();
    }

    /** Null when either end is unknown. */
    public Estimate estimate(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng) {
        if (fromLat == null || fromLng == null || toLat == null || toLng == null) {
            return null;
        }
        if (properties != null && properties.googleConfigured()) {
            Estimate road = road(fromLat, fromLng, toLat, toLng);
            if (road != null) {
                return road;
            }
        }
        Double km = DispatchMapper.distanceBetween(fromLat, fromLng, toLat, toLng);
        return new Estimate(BigDecimal.valueOf(km), DistanceSource.STRAIGHT_LINE, null);
    }

    private Estimate road(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng) {
        Map<String, Object> body = Map.of(
                "origin", point(fromLat, fromLng),
                "destination", point(toLat, toLng),
                "travelMode", "DRIVE",
                // Traffic-unaware keeps the request on the Essentials SKU.
                "routingPreference", "TRAFFIC_UNAWARE");
        try {
            RoutesResponse response = http.post()
                    .uri(COMPUTE_ROUTES)
                    .header("X-Goog-Api-Key", properties.googleApiKey())
                    .header("X-Goog-FieldMask", "routes.distanceMeters,routes.duration")
                    .body(body)
                    .retrieve()
                    .body(RoutesResponse.class);
            if (response == null || response.routes() == null || response.routes().isEmpty()) {
                log.info("Google Routes found no driving route; using a straight line");
                return null;
            }
            Route route = response.routes().getFirst();
            if (route.distanceMeters() == null) {
                return null;
            }
            BigDecimal km = BigDecimal.valueOf(Math.round(route.distanceMeters() / 100.0) / 10.0);
            return new Estimate(km, DistanceSource.ROAD, minutes(route.duration()));
        } catch (RuntimeException e) {
            // Never the key: only what went wrong.
            log.warn("Google Routes request failed ({}); using a straight line", e.getClass().getSimpleName());
            return null;
        }
    }

    private static Map<String, Object> point(BigDecimal lat, BigDecimal lng) {
        return Map.of("location", Map.of("latLng",
                Map.of("latitude", lat.doubleValue(), "longitude", lng.doubleValue())));
    }

    /** Google writes durations as seconds with an "s" suffix: "1234s". */
    static Integer minutes(String duration) {
        if (duration == null || !duration.endsWith("s")) {
            return null;
        }
        try {
            double seconds = Double.parseDouble(duration.substring(0, duration.length() - 1));
            return (int) Math.round(seconds / 60.0);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static SimpleClientHttpRequestFactory timeouts() {
        // Called while the technician waits for "Arrived" to save: short, then a straight line.
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(4));
        return factory;
    }

    record RoutesResponse(List<Route> routes) {}

    record Route(Long distanceMeters, String duration) {}
}
