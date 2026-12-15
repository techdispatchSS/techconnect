package silver.solutions.techconnect.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import silver.solutions.techconnect.config.TechConnectProperties;

/**
 * Applies {@link AuthThrottle}'s per-address limit before any password is checked: each check is
 * deliberately slow (bcrypt), so a flood of them would otherwise also tie up the server.
 */
@Component
public class AuthThrottleFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AuthThrottleFilter.class);

    private static final Set<String> PATHS = Set.of(
            "/v1/auth/login",
            "/v1/auth/activate",
            "/v1/auth/forgot-password",
            "/v1/auth/reset-password");

    private final AuthThrottle throttle;
    private final TechConnectProperties properties;

    public AuthThrottleFilter(AuthThrottle throttle, TechConnectProperties properties) {
        this.throttle = throttle;
        this.properties = properties;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !"POST".equals(request.getMethod()) || !PATHS.contains(path);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String client = ClientIp.resolve(request, properties.security().trustedProxyHops());
        long retryAfter = throttle.acquire(client);
        if (retryAfter > 0) {
            log.warn("Sign-in requests throttled for {}", client);
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", Long.toString(retryAfter));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(
                    "{\"error\":\"Too many attempts from your connection. Please try again later.\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
