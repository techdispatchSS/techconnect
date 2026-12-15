package silver.solutions.techconnect.service;

import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import silver.solutions.techconnect.config.TechConnectProperties;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.repository.UserRepository;

/**
 * Tracks consecutive failed logins and locks an account once they cross the threshold (§9.2).
 *
 * <p>Both methods lock the user's row while they read and write it. Without that, wrong passwords
 * sent at the same moment all read the same count and write back the same next one, so any number
 * of them could be tried without the account ever locking.
 *
 * <p>Each is its own short transaction. Call them with none open: a failed login ends by
 * throwing, which would otherwise undo the count, and a second connection per sign-in is what
 * used to exhaust the pool.
 */
@Service
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    private final UserRepository users;
    private final TechConnectProperties properties;

    public LoginAttemptService(UserRepository users, TechConnectProperties properties) {
        this.users = users;
        this.properties = properties;
    }

    @Transactional
    public void recordFailure(UUID userId, String email, String sourceIp) {
        users.lockById(userId).ifPresent(user -> {
            int attempts = user.getFailedLoginAttempts() + 1;
            int max = properties.login().maxFailedAttempts();
            user.setFailedLoginAttempts(attempts);

            if (attempts >= max) {
                user.setLockedUntil(Instant.now().plus(properties.login().lockDuration()));
                log.warn("Account {} locked for {} after {} failed attempts (latest from {})",
                        email, properties.login().lockDuration(), attempts, sourceIp);
            } else {
                log.warn("Failed login {} of {} for {} from {}", attempts, max, email, sourceIp);
            }

            users.save(user);
        });
    }

    /**
     * Clears the counter once the right password was given, unless the account has been locked or
     * deactivated, and returns the account as it stands now for the caller to judge.
     */
    @Transactional
    public User recordSuccess(UUID userId) {
        User user = users.lockById(userId).orElseThrow();
        if (!user.isLocked() && user.isActive()) {
            clear(user);
        }
        return user;
    }

    /** Resets the counter on an account being saved by the caller. */
    public void clear(User user) {
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
    }
}
