package silver.solutions.techconnect.service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import silver.solutions.techconnect.config.TechConnectProperties;
import silver.solutions.techconnect.dto.request.admin.CreateUserRequest;
import silver.solutions.techconnect.dto.request.admin.UpdateUserRequest;
import silver.solutions.techconnect.dto.response.admin.CreateUserResponse;
import silver.solutions.techconnect.dto.response.admin.InviteResponse;
import silver.solutions.techconnect.dto.response.admin.UserResponse;
import silver.solutions.techconnect.dto.response.common.PageResponse;
import silver.solutions.techconnect.entity.Address;
import silver.solutions.techconnect.entity.AdminAuditAction;
import silver.solutions.techconnect.entity.TechnicianProfile;
import silver.solutions.techconnect.entity.TechnicianStatus;
import silver.solutions.techconnect.entity.TokenPurpose;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.entity.UserRole;
import silver.solutions.techconnect.entity.UserStatus;
import silver.solutions.techconnect.exception.ApiException;
import silver.solutions.techconnect.mapper.AddressMapper;
import silver.solutions.techconnect.mapper.UserMapper;
import silver.solutions.techconnect.repository.TechnicianProfileRepository;
import silver.solutions.techconnect.repository.UserRepository;
import silver.solutions.techconnect.repository.UserSpecifications;
import silver.solutions.techconnect.security.SessionsRevoked;
import silver.solutions.techconnect.util.ChangeTracker;
import silver.solutions.techconnect.util.Strings;

/**
 * Onboarding and offboarding of Controllers and Technicians (PRD §2 MVP scope, story M-06).
 *
 * <p>Access is restricted to the MANAGER role in {@code SecurityConfig}; per FR-01 the
 * Manager is the administrator. Every mutating method here writes an audit row in the same
 * transaction as the change itself.
 */
@Service
public class AdminUserService {

    private static final Logger log = LoggerFactory.getLogger(AdminUserService.class);

    private final UserRepository users;
    private final TechnicianProfileRepository technicianProfiles;
    private final ActivationTokenService activationTokens;
    private final NotificationService notifications;
    private final AdminAuditService audit;
    private final TechConnectProperties properties;
    private final UserMapper userMapper;
    private final AddressMapper addressMapper;
    private final ApplicationEventPublisher events;

    public AdminUserService(
            UserRepository users,
            TechnicianProfileRepository technicianProfiles,
            ActivationTokenService activationTokens,
            NotificationService notifications,
            AdminAuditService audit,
            TechConnectProperties properties,
            UserMapper userMapper,
            AddressMapper addressMapper,
            ApplicationEventPublisher events) {
        this.users = users;
        this.technicianProfiles = technicianProfiles;
        this.activationTokens = activationTokens;
        this.notifications = notifications;
        this.audit = audit;
        this.properties = properties;
        this.userMapper = userMapper;
        this.addressMapper = addressMapper;
        this.events = events;
    }

    /**
     * @param actorId the signed-in Manager, excluded from the results — they maintain their
     *     own details through the profile menu, not by administering themselves
     */
    @Transactional(readOnly = true)
    public PageResponse<UserResponse> list(
            UUID actorId, UserRole role, UserStatus status, String query, Pageable pageable) {

        Page<User> page = users.findAll(
                UserSpecifications.matching(role, status, query, actorId), pageable);

        // One query for every technician profile on the page, rather than one per row.
        Map<UUID, TechnicianStatus> technicianStatuses = technicianStatusesFor(page);

        return PageResponse.of(page, user ->
                userMapper.toUserResponse(user, technicianStatuses.get(user.getId())));
    }

    @Transactional(readOnly = true)
    public UserResponse get(UUID id) {
        User user = require(id);
        return userMapper.toUserResponse(user, technicianStatusOf(user));
    }

    /**
     * Creates a Controller or Technician in {@link UserStatus#PENDING_ACTIVATION} and issues
     * an activation link. No password is set here: the Manager never sees or transmits one.
     */
    @Transactional
    public CreateUserResponse create(UUID actorId, CreateUserRequest request) {
        return provision(
                actorId,
                request.firstName(),
                request.lastName(),
                request.email(),
                request.phone(),
                addressMapper.toEntity(request.address()),
                request.role());
    }

    /**
     * Approving a technician application creates the account through exactly the same path as
     * "Add user", so an approved applicant ends up indistinguishable from one a Manager added by
     * hand: pending activation, a technician profile, an audit row and an emailed invite.
     */
    @Transactional
    public CreateUserResponse provisionTechnician(
            UUID actorId,
            String firstName,
            String lastName,
            String email,
            String phone,
            Address address) {
        return provision(actorId, firstName, lastName, email, phone, address, UserRole.TECHNICIAN);
    }

    private CreateUserResponse provision(
            UUID actorId,
            String firstName,
            String lastName,
            String email,
            String phone,
            Address address,
            UserRole role) {

        if (users.existsByEmailIgnoreCase(email)) {
            throw ApiException.conflict("A user with that email address already exists.");
        }

        User user = new User();
        // Onboarding collects first/last name as two fields, but the rest of the app (JWT
        // claims, audit log, initials, invite/notification copy) only ever wants a single
        // display name — so they're joined once here rather than threading first/last through
        // every consumer.
        user.setName((firstName.trim() + " " + lastName.trim()).trim());
        user.setEmail(email.trim());
        user.setPhone(Strings.blankToNull(phone));
        user.setAddress(address);
        user.setRole(role);
        user.setStatus(UserStatus.PENDING_ACTIVATION);
        user.setCreatedBy(actorId);
        users.save(user);

        if (role == UserRole.TECHNICIAN) {
            technicianProfiles.save(TechnicianProfile.forUser(user.getId()));
        }

        audit.record(actorId, AdminAuditAction.USER_CREATED, user.getId(),
                Map.of("email", user.getEmail(), "role", role.name()));

        String activationUrl = issueInvite(user);
        log.info("User {} onboarded as {} by {}", user.getEmail(), role, actorId);

        return new CreateUserResponse(
                userMapper.toUserResponse(user, technicianStatusOf(user)), activationUrl);
    }

    @Transactional
    public UserResponse update(UUID actorId, UUID id, UpdateUserRequest request) {
        User user = require(id);
        UserRole newRole = request.role();

        // A Manager editing themselves here could demote away the last administrator. They
        // maintain their own name, phone and address through the profile menu instead.
        if (user.getId().equals(actorId)) {
            throw ApiException.badRequest(
                    "Edit your own details from your profile menu, not the user list.");
        }

        ChangeTracker tracker = new ChangeTracker();
        tracker.apply("name", user.getName(), request.name().trim(), user::setName);
        tracker.apply("phone", user.getPhone(), Strings.blankToNull(request.phone()), user::setPhone);

        // Only a Manager reaches this method at all, which is what enforces "the admin is the
        // only one able to change an address".
        tracker.apply("address", user.getAddress(), addressMapper.toEntity(request.address()),
                user::setAddress);

        boolean roleChanged = user.getRole() != newRole;
        UserRole previousRole = user.getRole();
        if (roleChanged) {
            tracker.record("role", previousRole.name(), newRole.name());
            user.setRole(newRole);
            // A role change alters what the token's authorities should be, so the old token
            // must not keep working with the old role for the rest of its 8 hours.
            user.setTokenVersion(user.getTokenVersion() + 1);
            events.publishEvent(new SessionsRevoked(user.getId()));
        }

        users.save(user);

        if (roleChanged) {
            syncTechnicianProfile(user, previousRole);
            audit.record(actorId, AdminAuditAction.USER_ROLE_CHANGED, user.getId(), tracker.changes());
        } else if (!tracker.isEmpty()) {
            audit.record(actorId, AdminAuditAction.USER_UPDATED, user.getId(), tracker.changes());
        }

        return userMapper.toUserResponse(user, technicianStatusOf(user));
    }

    /**
     * Offboards a user (M-06). This is a soft-disable: the row stays, because jobs and audit
     * history point at it and FR-09 forbids destroying that trail.
     */
    @Transactional
    public UserResponse deactivate(UUID actorId, UUID id) {
        User user = require(id);

        if (user.getId().equals(actorId)) {
            throw ApiException.badRequest("You cannot deactivate your own account.");
        }
        if (user.getStatus() == UserStatus.DISABLED) {
            return userMapper.toUserResponse(user, technicianStatusOf(user));
        }

        user.setStatus(UserStatus.DISABLED);
        // Without this the user's existing token would keep working for up to 8 more hours.
        user.setTokenVersion(user.getTokenVersion() + 1);
        users.save(user);
        events.publishEvent(new SessionsRevoked(user.getId()));

        technicianProfiles.findById(user.getId()).ifPresent(profile -> {
            profile.setStatus(TechnicianStatus.OFFLINE);
            technicianProfiles.save(profile);
        });

        audit.record(actorId, AdminAuditAction.USER_DEACTIVATED, user.getId(),
                Map.of("email", user.getEmail()));

        // Their session was just revoked mid-use; tell them why rather than leaving them to
        // discover it at the next sign-in.
        notifications.sendAccountDeactivated(user);

        log.info("User {} deactivated by {}", user.getEmail(), actorId);
        return userMapper.toUserResponse(user, technicianStatusOf(user));
    }

    /**
     * Brings an offboarded user back. They return to {@code PENDING_ACTIVATION} if they never
     * set a password, otherwise straight to {@code ACTIVE} with their old credentials intact.
     */
    @Transactional
    public UserResponse reactivate(UUID actorId, UUID id) {
        User user = require(id);

        if (user.getStatus() != UserStatus.DISABLED) {
            return userMapper.toUserResponse(user, technicianStatusOf(user));
        }

        user.setStatus(user.getPasswordHash() == null
                ? UserStatus.PENDING_ACTIVATION
                : UserStatus.ACTIVE);
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        users.save(user);

        audit.record(actorId, AdminAuditAction.USER_REACTIVATED, user.getId(),
                Map.of("email", user.getEmail(), "restoredTo", user.getStatus().name()));

        // A reinstated user who never activated still needs their invite link, so send that
        // rather than a sign-in prompt they cannot yet act on.
        if (user.getStatus() == UserStatus.PENDING_ACTIVATION) {
            issueInvite(user);
        } else {
            notifications.sendAccountReactivated(user, signInUrl());
        }

        log.info("User {} reactivated by {}", user.getEmail(), actorId);
        return userMapper.toUserResponse(user, technicianStatusOf(user));
    }

    /** Issues a fresh invite, which also invalidates whatever link was sent previously. */
    @Transactional
    public InviteResponse resendInvite(UUID actorId, UUID id) {
        User user = require(id);

        if (user.getStatus() == UserStatus.DISABLED) {
            throw ApiException.badRequest("Reactivate this account before inviting them again.");
        }
        if (user.getStatus() == UserStatus.ACTIVE) {
            throw ApiException.badRequest(
                    "This user has already activated. Ask them to use 'forgot password' instead.");
        }

        audit.record(actorId, AdminAuditAction.INVITE_RESENT, user.getId(),
                Map.of("email", user.getEmail()));

        return new InviteResponse(issueInvite(user));
    }

    private String signInUrl() {
        String base = properties.appBaseUrl();
        return (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + "/login";
    }

    private String issueInvite(User user) {
        String token = activationTokens.issue(user.getId(), TokenPurpose.ACTIVATION);
        String url = activationTokens.activationUrl(token);
        notifications.sendActivationInvite(user, url);
        return url;
    }

    /**
     * Technicians need a profile row for the dispatch availability list (FR-04); other roles
     * do not. Keep the two in step when a role changes rather than leaving an orphan.
     */
    private void syncTechnicianProfile(User user, UserRole previousRole) {
        if (user.getRole() == UserRole.TECHNICIAN) {
            if (technicianProfiles.findById(user.getId()).isEmpty()) {
                technicianProfiles.save(TechnicianProfile.forUser(user.getId()));
            }
        } else if (previousRole == UserRole.TECHNICIAN) {
            // Park the profile offline rather than deleting it: dispatch_responses and jobs
            // may still reference this user's history as a technician.
            technicianProfiles.findById(user.getId()).ifPresent(profile -> {
                profile.setStatus(TechnicianStatus.OFFLINE);
                technicianProfiles.save(profile);
            });
        }
    }

    private Map<UUID, TechnicianStatus> technicianStatusesFor(Page<User> page) {
        var technicianIds = page.getContent().stream()
                .filter(user -> user.getRole() == UserRole.TECHNICIAN)
                .map(User::getId)
                .toList();

        Map<UUID, TechnicianStatus> statuses = new HashMap<>();
        if (!technicianIds.isEmpty()) {
            technicianProfiles.findAllById(technicianIds)
                    .forEach(profile -> statuses.put(profile.getUserId(), profile.getStatus()));
        }
        return statuses;
    }

    private TechnicianStatus technicianStatusOf(User user) {
        if (user.getRole() != UserRole.TECHNICIAN) {
            return null;
        }
        return technicianProfiles.findById(user.getId())
                .map(TechnicianProfile::getStatus)
                .orElse(null);
    }

    private User require(UUID id) {
        return users.findById(id).orElseThrow(() -> ApiException.notFound("User not found"));
    }
}
