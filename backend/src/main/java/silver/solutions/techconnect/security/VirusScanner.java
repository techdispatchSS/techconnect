package silver.solutions.techconnect.security;

import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import silver.solutions.techconnect.exception.ApiException;

/**
 * Checks an upload with ClamAV before it is stored, over clamd's own INSTREAM protocol: the bytes
 * go out in length-prefixed chunks, and one line comes back.
 *
 * <p>With no address configured nothing is scanned, and the startup log says so. Once one is
 * configured a file that cannot be scanned is refused, so an outage of the scanner never turns
 * into a way past it.
 */
@Component
public class VirusScanner {

    private static final Logger log = LoggerFactory.getLogger(VirusScanner.class);

    private static final int CHUNK_BYTES = 64 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 2_000;
    private static final int READ_TIMEOUT_MS = 10_000;
    private static final int MAX_REPLY_BYTES = 1_024;

    private final String host;
    private final int port;

    public VirusScanner(
            @Value("${techconnect.virus-scan.host:}") String host,
            @Value("${techconnect.virus-scan.port:3310}") int port) {
        this.host = host.trim();
        this.port = port;
        if (this.host.isEmpty()) {
            log.warn("Uploads are NOT scanned for viruses: CLAMAV_HOST is not set");
        } else {
            log.info("Uploads are scanned for viruses by ClamAV at {}:{}", this.host, port);
        }
    }

    /** Returns only for a file that may be stored. {@code label} names it in the message. */
    public void requireClean(byte[] bytes, String label) {
        if (host.isEmpty()) {
            return;
        }
        String reply;
        try {
            reply = scan(bytes);
        } catch (IOException e) {
            log.error("Could not scan an upload for viruses; it was refused", e);
            throw unavailable();
        }
        if (reply.endsWith("FOUND")) {
            log.warn("Refused an infected upload: {}", reply);
            throw ApiException.badRequest(label + " was refused because a virus was found in it.");
        }
        if (!reply.equals("stream: OK")) {
            log.error("Unexpected answer from the virus scanner; the upload was refused: {}", reply);
            throw unavailable();
        }
    }

    private String scan(byte[] bytes) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            for (int at = 0; at < bytes.length; at += CHUNK_BYTES) {
                int size = Math.min(CHUNK_BYTES, bytes.length - at);
                out.writeInt(size);
                out.write(bytes, at, size);
            }
            out.writeInt(0);
            out.flush();
            return new String(socket.getInputStream().readNBytes(MAX_REPLY_BYTES), StandardCharsets.UTF_8)
                    .replace("\0", "").trim();
        }
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "Files can't be checked for viruses right now. Please try again in a few minutes.");
    }
}
