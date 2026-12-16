package silver.solutions.techconnect.security;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.repository.UserRepository;

/**
 * Ends live-update sockets along with the sign-in they were opened with. The token is only
 * checked when a socket connects, so without this one left open would go on receiving updates
 * after its user was deactivated, or after the token's 8 hours were up.
 *
 * <p>A change made through this instance closes the user's sockets at once. The sweep catches the
 * rest: tokens that have run out, and changes made through another instance.
 */
@Component
public class LiveConnections {

    private static final Logger log = LoggerFactory.getLogger(LiveConnections.class);

    /** Who a socket belongs to, as its token said when it connected. */
    record SignIn(UUID userId, int tokenVersion, Instant expiresAt) {}

    private final Map<String, WebSocketSession> sockets = new ConcurrentHashMap<>();
    private final Map<String, SignIn> signIns = new ConcurrentHashMap<>();
    private final UserRepository users;

    public LiveConnections(UserRepository users) {
        this.users = users;
    }

    public void opened(WebSocketSession socket) {
        sockets.put(socket.getId(), socket);
    }

    public void closed(WebSocketSession socket) {
        sockets.remove(socket.getId());
        signIns.remove(socket.getId());
    }

    void signedIn(String socketId, SignIn signIn) {
        signIns.put(socketId, signIn);
        // It may have closed while the token was being checked, and would then never be removed.
        if (!sockets.containsKey(socketId)) {
            signIns.remove(socketId);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRevoked(SessionsRevoked event) {
        closeWhere(signIn -> signIn.userId().equals(event.userId()));
    }

    @Scheduled(fixedDelayString = "${techconnect.security.live-connection-sweep:PT30S}")
    public void sweep() {
        if (signIns.isEmpty()) {
            return;
        }
        Set<UUID> ids = signIns.values().stream().map(SignIn::userId).collect(Collectors.toSet());
        Map<UUID, User> current =
                users.findAllById(ids).stream().collect(Collectors.toMap(User::getId, u -> u));
        Instant now = Instant.now();
        closeWhere(signIn -> {
            if (!ids.contains(signIn.userId())) {
                return false; // Connected since; the next sweep looks at it.
            }
            User user = current.get(signIn.userId());
            return user == null
                    || !user.isActive()
                    || user.getTokenVersion() != signIn.tokenVersion()
                    || !now.isBefore(signIn.expiresAt());
        });
    }

    private void closeWhere(Predicate<SignIn> ended) {
        signIns.forEach((socketId, signIn) -> {
            WebSocketSession socket = sockets.get(socketId);
            if (socket == null || !ended.test(signIn)) {
                return;
            }
            try {
                socket.close(CloseStatus.POLICY_VIOLATION);
                log.info("Closed a live connection of user {}: the sign-in has ended", signIn.userId());
            } catch (IOException | RuntimeException e) {
                log.warn("Could not close a live connection of user {}", signIn.userId(), e);
            }
        });
    }
}
