package silver.solutions.techconnect.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import silver.solutions.techconnect.exception.ApiException;

/** Against a stand-in that speaks clamd's INSTREAM protocol and records what it was sent. */
class VirusScannerTest {

    private static final byte[] FILE = "x".repeat(150_000).getBytes(StandardCharsets.US_ASCII);

    @Test
    void sendsTheWholeFileAndAcceptsACleanOne() throws Exception {
        try (ServerSocket server = listen()) {
            CompletableFuture<byte[]> received = answer(server, "stream: OK\0");

            scannerFor(server).requireClean(FILE, "\"cert.pdf\"");

            assertThat(received.get()).isEqualTo(FILE);
        }
    }

    @Test
    void refusesAnInfectedFile() throws Exception {
        try (ServerSocket server = listen()) {
            answer(server, "stream: Eicar-Test-Signature FOUND\0");

            ApiException refused = assertThrows(ApiException.class,
                    () -> scannerFor(server).requireClean(FILE, "\"cert.pdf\""));

            assertThat(refused.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(refused).hasMessage("\"cert.pdf\" was refused because a virus was found in it.");
        }
    }

    @Test
    void refusesEverythingWhileItCannotScan() throws Exception {
        try (ServerSocket server = listen()) {
            answer(server, "INSTREAM size limit exceeded. ERROR\0");
            assertThat(assertThrows(ApiException.class, () -> scannerFor(server).requireClean(FILE, "A file"))
                    .getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        }
        ServerSocket gone = listen();
        gone.close();
        assertThat(assertThrows(ApiException.class, () -> scannerFor(gone).requireClean(FILE, "A file"))
                .getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void scansNothingWhenNoScannerIsConfigured() {
        assertThatCode(() -> new VirusScanner(" ", 3310).requireClean(FILE, "A file")).doesNotThrowAnyException();
    }

    private static ServerSocket listen() throws IOException {
        return new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    }

    private static VirusScanner scannerFor(ServerSocket server) {
        return new VirusScanner(InetAddress.getLoopbackAddress().getHostAddress(), server.getLocalPort());
    }

    private static CompletableFuture<byte[]> answer(ServerSocket server, String reply) {
        return CompletableFuture.supplyAsync(() -> {
            try (Socket socket = server.accept()) {
                DataInputStream in = new DataInputStream(socket.getInputStream());
                assertThat(new String(in.readNBytes(10), StandardCharsets.US_ASCII)).isEqualTo("zINSTREAM\0");
                ByteArrayOutputStream file = new ByteArrayOutputStream();
                for (int size = in.readInt(); size > 0; size = in.readInt()) {
                    file.write(in.readNBytes(size));
                }
                socket.getOutputStream().write(reply.getBytes(StandardCharsets.US_ASCII));
                return file.toByteArray();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }
}
