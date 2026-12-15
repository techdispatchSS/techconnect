package silver.solutions.techconnect.security;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Limits on the public sign-in and password endpoints, on top of each account's own lockout. The
 * lockout stops many guesses at one account; this stops one address trying a few passwords on
 * every account, and stops anyone filling a person's inbox with reset emails.
 *
 * <p>Per address the limit is generous, since a whole office shares one. There is no limit across
 * everyone: it would let one attacker stop all sign-ins. In memory and per instance, like
 * {@link SubmissionThrottle}.
 */
@Component
public class AuthThrottle {

    private static final int CURRENT_PASSWORD_TRIES = 10;

    private final SubmissionThrottle perAddress;
    private final SubmissionThrottle resetEmails;
    private final SubmissionThrottle currentPasswords;

    @Autowired
    public AuthThrottle(
            @Value("${techconnect.security.auth-requests-per-ip:100}") int requestsPerIp,
            @Value("${techconnect.security.auth-window:PT15M}") Duration window,
            @Value("${techconnect.security.reset-emails-per-hour:3}") int resetEmailsPerHour) {
        this(requestsPerIp, window, resetEmailsPerHour, Clock.systemUTC());
    }

    AuthThrottle(int requestsPerIp, Duration window, int resetEmailsPerHour, Clock clock) {
        this.perAddress = new SubmissionThrottle(requestsPerIp, Integer.MAX_VALUE, window, clock);
        this.resetEmails =
                new SubmissionThrottle(resetEmailsPerHour, Integer.MAX_VALUE, Duration.ofHours(1), clock);
        this.currentPasswords =
                new SubmissionThrottle(CURRENT_PASSWORD_TRIES, Integer.MAX_VALUE, window, clock);
    }

    /** Whether this signed-in user may have another go at their current password. */
    public boolean mayTryCurrentPassword(UUID userId) {
        return currentPasswords.acquire(userId.toString()) == 0;
    }

    /** 0 when this address may go ahead, otherwise the seconds until it may. */
    public long acquire(String clientAddress) {
        return perAddress.acquire(clientAddress);
    }

    /** Whether another reset email may go to this mailbox yet. */
    public boolean mayEmailReset(String email) {
        return resetEmails.acquire(email.trim().toLowerCase(Locale.ROOT)) == 0;
    }
}
