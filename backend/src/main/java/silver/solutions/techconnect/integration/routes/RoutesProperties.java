package silver.solutions.techconnect.integration.routes;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Driving distances for the controller's travel figures. A blank {@code googleApiKey} means no
 * routing service: distances are straight lines, labelled as such.
 *
 * @param googleApiKey a Google Maps Platform key with the Routes API enabled. A secret. Restrict
 *     it to the Routes API in the Google Cloud console
 */
@ConfigurationProperties(prefix = "techconnect.routes")
public record RoutesProperties(String googleApiKey) {

    public boolean googleConfigured() {
        return googleApiKey != null && !googleApiKey.isBlank();
    }
}
