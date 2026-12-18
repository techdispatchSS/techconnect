package silver.solutions.techconnect.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import silver.solutions.techconnect.dto.request.auth.UpdateProfileRequest;
import silver.solutions.techconnect.dto.response.auth.LoginResponse;
import silver.solutions.techconnect.dto.response.auth.ProfileResponse;
import silver.solutions.techconnect.entity.AdminAuditAction;
import silver.solutions.techconnect.entity.TokenPurpose;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.entity.UserRole;
import silver.solutions.techconnect.entity.UserStatus;
import silver.solutions.techconnect.exception.ApiException;
import silver.solutions.techconnect.mapper.AddressMapper;
import silver.solutions.techconnect.mapper.UserMapper;
import silver.solutions.techconnect.repository.UserRepository;
import silver.solutions.techconnect.security.AuthThrottle;
import silver.solutions.techconnect.security.PasswordStrength;
import silver.solutions.techconnect.security.SessionsRevoked;
import silver.solutions.techconnect.security.WorkLimit;
import silver.solutions.techconnect.util.ChangeTracker;
import silver.solutions.techconnect.util.Strings;

/** Login, activation, and password lifecycle (PRD FR-01, §8.1, §9.2). */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** §8.1 specifies this exact message for a failed login. */
    private static final String INVALID_CREDENTIALS = "Invalid credentials";

    /** Shown only after the correct password was supplied — see {@link #login}. */
    private static final String ACCOUNT_DEACTIVATED =
            "Your account has been deactivated. Contact your manager to restore access.";

    private static final String ACCOUNT_LOCKED =
            "Too many failed sign-in attempts. Try again shortly, or reset your password.";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final WorkLimit signInLimit = new WorkLimit(
            Math.max(1, Runtime.getRuntime().availableProcessors() / 2), Duration.ofSeconds(45),
            "Many people are signing in right now. Please try again in a minute.");
    private final JwtService jwtService;
    private final ActivationTokenService activationTokens;
    private final NotificationService notifications;
    private final LoginAttemptService loginAttempts;
    private final AdminAuditService audit;
    private final UserMapper userMapper;
    private final AddressMapper addressMapper;
    private final AuthThrottle throttle;
    private final ApplicationEventPublisher events;
    /** Checked when there is no real hash, so those sign-ins take as long as any other. */
    private final String decoyHash;

    public AuthService(
            UserRepository users,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            ActivationTokenService activationTokens,
            NotificationService notifications,
            LoginAttemptService loginAttempts,
            AdminAuditService audit,
            UserMapper userMapper,
            AddressMapper addressMapper,
            AuthThrottle throttle,
            ApplicationEventPublisher events) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.activationTokens = activationTokens;
        this.notifications = notifications;
        this.loginAttempts = loginAttempts;
        this.audit = audit;
        this.userMapper = userMapper;
        this.addressMapper = addressMapper;
        this.throttle = throttle;
        this.events = events;
        this.decoyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /**
     * Authenticates, and explains itself only to someone who proved they own the account.
     *
     * <p>The password is verified <em>before</em> account status is considered, and the
     * generic "Invalid credentials" of §8.1 is used for every case where it was not correct:
     * unknown address, wrong password, or an account that has never been activated. Only once
     * the password matches will this say why sign-in was refused.
     *
     * <p>That ordering is the whole point. Announcing "this account is deactivated" to any
     * caller would turn the login endpoint into a directory — probe addresses, learn who works
     * here and who used to. Requiring the correct password first means a genuine offboarded
     * technician gets a straight answer while an attacker learns nothing they did not already
     * know. This is a deliberate, narrow divergence from §8.1, which specifies the generic
     * message for all 401s.
     *
     * <p>Deliberately not one transaction. The password check is slow by design, and holding a
     * database connection through it (while recording a failure took a second one) let a couple
     * of dozen wrong passwords at once use up the pool and freeze the app for everyone.
     */
    public LoginResponse login(String email, String rawPassword, String sourceIp) {
        Optional<User> found = users.findByEmailIgnoreCase(email);

        if (found.isEmpty()) {
            passwordMatches(rawPassword, decoyHash);
            log.warn("Failed login for unknown email {} from {}", email, sourceIp);
            throw unauthorized(INVALID_CREDENTIALS);
        }

        User known = found.get();

        // PENDING_ACTIVATION has no hash, so there is no password to prove ownership with.
        // Staying generic here keeps invited-but-inactive accounts undiscoverable.
        if (known.getPasswordHash() == null) {
            passwordMatches(rawPassword, decoyHash);
            log.warn("Login attempt on {} account {} from {}", known.getStatus(), email, sourceIp);
            throw unauthorized(INVALID_CREDENTIALS);
        }

        if (!passwordMatches(rawPassword, known.getPasswordHash())) {
            loginAttempts.recordFailure(known.getId(), email, sourceIp);
            throw unauthorized(INVALID_CREDENTIALS);
        }

        // Read again, as the account may have been locked, deactivated or given a new password
        // while this one was being checked.
        User user = loginAttempts.recordSuccess(known.getId());
        if (!known.getPasswordHash().equals(user.getPasswordHash())) {
            throw unauthorized(INVALID_CREDENTIALS);
        }

        // Password confirmed from here on, so the caller owns this account and may be told why.
        if (user.isLocked()) {
            log.warn("Correct password on locked account {} from {}", email, sourceIp);
            throw unauthorized(ACCOUNT_LOCKED);
        }

        if (user.getStatus() == UserStatus.DISABLED) {
            log.warn("Correct password on deactivated account {} from {}", email, sourceIp);
            throw unauthorized(ACCOUNT_DEACTIVATED);
        }

        if (!user.isActive()) {
            log.warn("Login attempt on {} account {} from {}", user.getStatus(), email, sourceIp);
            throw unauthorized(INVALID_CREDENTIALS);
        }

        JwtService.IssuedToken token = jwtService.issue(user);
        return new LoginResponse(
                token.value(),
                user.getRole().name(),
                user.getId().toString(),
                user.getName());
    }

    /**
     * Checking a password is slow on purpose, and takes a processor to itself. A rush of sign-ins
     * takes turns on half of them, leaving the rest for the people already working.
     */
    private boolean passwordMatches(String rawPassword, String hash) {
        return signInLimit.run(() -> passwordEncoder.matches(rawPassword, hash));
    }

    @Transactional(readOnly = true)
    public ProfileResponse profile(UUID userId) {
        return userMapper.toProfileResponse(require(userId));
    }

    /**
     * Self-service edit of the signed-in user's own record.
     *
     * <p>Address is applied only for a MANAGER. For a technician the address is the origin
     * point for distance-based job matching, so letting them edit it would let them quietly
     * change which jobs they get offered — that is a dispatch decision, and it stays with the
     * Manager. A non-manager's submitted address is ignored rather than rejected, so a stale
     * client cannot fail a legitimate name change.
     *
     * <p>Recorded with actor and target both set to {@code userId} — the audit trail (FR-09)
     * distinguishes a self-edit from a Manager editing someone else via the action itself
     * ({@link AdminAuditAction#SELF_PROFILE_UPDATED} vs {@link AdminAuditAction#USER_UPDATED}),
     * not by actor-equals-target alone, so a filter on either action reads unambiguously.
     */
    @Transactional
    public ProfileResponse updateProfile(UUID userId, UpdateProfileRequest request) {
        User user = require(userId);
        ChangeTracker tracker = new ChangeTracker();

        tracker.apply("name", user.getName(), request.name().trim(), user::setName);
        tracker.apply("phone", user.getPhone(), Strings.blankToNull(request.phone()), user::setPhone);

        if (user.getRole() == UserRole.MANAGER && request.address() != null) {
            tracker.apply("address", user.getAddress(), addressMapper.toEntity(request.address()),
                    user::setAddress);
        }

        users.save(user);

        if (!tracker.isEmpty()) {
            audit.record(userId, AdminAuditAction.SELF_PROFILE_UPDATED, userId, tracker.changes());
        }

        return userMapper.toProfileResponse(user);
    }

    /**
     * Records the zone the caller's browser is in, so times in their emails are said in it. Only
     * a real IANA region id is accepted: this is read back and used to format dates, so anything
     * else is refused rather than stored. Not an audited change: it is a display preference that
     * follows the person's device, not an edit of their record.
     */
    @Transactional
    public ProfileResponse updateTimeZone(UUID userId, String timeZone) {
        String zone = timeZone == null ? "" : timeZone.trim();
        if (!java.time.ZoneId.getAvailableZoneIds().contains(zone)) {
            throw ApiException.badRequest("That is not a recognised time zone.");
        }
        User user = require(userId);
        if (!zone.equals(user.getTimeZone())) {
            user.setTimeZone(zone);
            users.save(user);
        }
        return userMapper.toProfileResponse(user);
    }

    /** Consumes an activation link and sets the user's first password. */
    @Transactional
    public void activate(String token, String rawPassword) {
        UUID userId = activationTokens.consume(token, TokenPurpose.ACTIVATION);
        User user = users.findById(userId)
                .orElseThrow(() -> ApiException.badRequest("This link is no longer valid."));

        if (user.getStatus() == UserStatus.DISABLED) {
            throw ApiException.badRequest("This account has been deactivated.");
        }

        PasswordStrength.require(rawPassword, user.getName(), user.getEmail());
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setStatus(UserStatus.ACTIVE);
        user.setActivatedAt(Instant.now());
        clearLockState(user);
        users.save(user);

        log.info("Account activated for {}", user.getEmail());
    }

    /**
     * Always completes without error, whether or not the address belongs to an account.
     * A 404 here would turn this endpoint into a way to enumerate every real user. The email goes
     * out after the answer does, as waiting for the mail server would give real addresses away.
     */
    @Transactional
    public void forgotPassword(String email) {
        if (!throttle.mayEmailReset(email)) {
            log.warn("Password reset for {} not sent: too many requests for that address", email);
            return;
        }
        users.findByEmailIgnoreCase(email)
                .filter(user -> user.getStatus() != UserStatus.DISABLED)
                .ifPresentOrElse(
                        user -> {
                            String token = activationTokens.issue(
                                    user.getId(), TokenPurpose.PASSWORD_RESET);
                            String url = activationTokens.passwordResetUrl(token);
                            afterCommit(() -> Thread.startVirtualThread(
                                    () -> notifications.sendPasswordReset(user, url)));
                        },
                        () -> log.info("Password reset requested for unknown or disabled "
                                + "address {} — no email sent", email));
    }

    @Transactional
    public void resetPassword(String token, String rawPassword) {
        UUID userId = activationTokens.consume(token, TokenPurpose.PASSWORD_RESET);
        User user = users.findById(userId)
                .orElseThrow(() -> ApiException.badRequest("This link is no longer valid."));

        if (user.getStatus() == UserStatus.DISABLED) {
            throw ApiException.badRequest("This account has been deactivated.");
        }

        PasswordStrength.require(rawPassword, user.getName(), user.getEmail());
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        // A reset is the remedy for a suspected compromise, so every session opened with
        // the old password has to stop working immediately.
        user.setTokenVersion(user.getTokenVersion() + 1);
        user.setStatus(UserStatus.ACTIVE);
        clearLockState(user);
        users.save(user);

        events.publishEvent(new SessionsRevoked(user.getId()));

        log.info("Password reset completed for {}", user.getEmail());
    }

    @Transactional
    public void changePassword(UUID userId, String currentPassword, String newPassword) {
        // Otherwise a phone left signed in could be used to guess the password without limit.
        if (!throttle.mayTryCurrentPassword(userId)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many attempts. Please try again in a few minutes.");
        }
        User user = users.findById(userId)
                .orElseThrow(() -> ApiException.notFound("User not found"));

        if (user.getPasswordHash() == null
                || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Current password is incorrect");
        }

        PasswordStrength.require(newPassword, user.getName(), user.getEmail());
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setTokenVersion(user.getTokenVersion() + 1);
        users.save(user);

        events.publishEvent(new SessionsRevoked(user.getId()));

        log.info("Password changed for {}", user.getEmail());
    }

    /** So the link is never mailed before the token behind it exists. */
    private static void afterCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    private User require(UUID userId) {
        return users.findById(userId).orElseThrow(() -> ApiException.notFound("User not found"));
    }

    private void clearLockState(User user) {
        loginAttempts.clear(user);
    }

    private static ApiException unauthorized(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, message);
    }
}
