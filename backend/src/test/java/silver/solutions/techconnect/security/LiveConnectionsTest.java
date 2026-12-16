package silver.solutions.techconnect.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.repository.UserRepository;

class LiveConnectionsTest {

    private final UserRepository users = mock(UserRepository.class);
    private final LiveConnections connections = new LiveConnections(users);

    @Test
    void theSweepClosesASocketWhoseTokenHasRunOut() throws Exception {
        UUID id = UUID.randomUUID();
        User user = mock(User.class);
        when(user.getId()).thenReturn(id);
        when(user.isActive()).thenReturn(true);
        when(users.findAllById(any())).thenReturn(List.of(user));
        WebSocketSession expired = open("old", id, Instant.now().minusSeconds(1));
        WebSocketSession current = open("new", id, Instant.now().plusSeconds(600));

        connections.sweep();

        verify(expired).close(CloseStatus.POLICY_VIOLATION);
        verify(current, never()).close(any());
    }

    private WebSocketSession open(String socketId, UUID userId, Instant expiresAt) {
        WebSocketSession socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn(socketId);
        connections.opened(socket);
        connections.signedIn(socketId, new LiveConnections.SignIn(userId, 0, expiresAt));
        return socket;
    }
}
