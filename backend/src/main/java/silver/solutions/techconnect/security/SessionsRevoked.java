package silver.solutions.techconnect.security;

import java.util.UUID;

/** Everything this user has open must end: deactivated, new password or new role. */
public record SessionsRevoked(UUID userId) {}
