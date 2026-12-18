package silver.solutions.techconnect.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Holds back uploads once the files being checked and stored add up to an eighth of the server's
 * memory. Each is read into memory whole, more than once over, so without this a few dozen large
 * ones together ran it out. By now the request has fully arrived (large files wait on disk), so a
 * slow sender can't hold a place.
 */
@Component
public class UploadLimit implements HandlerInterceptor {

    private static final String TAKEN = UploadLimit.class.getName() + ".taken";
    private static final long MB = 1024 * 1024;

    private final WorkLimit limit;

    @Autowired
    public UploadLimit() {
        this(new WorkLimit((int) Math.clamp(Runtime.getRuntime().maxMemory() / MB / 8, 16, 1024),
                Duration.ofSeconds(30), "Too many files are being uploaded right now. Please try again in a minute."));
    }

    UploadLimit(WorkLimit limit) {
        this.limit = limit;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request instanceof MultipartHttpServletRequest upload) {
            long bytes = upload.getMultiFileMap().values().stream()
                    .flatMap(java.util.List::stream).mapToLong(MultipartFile::getSize).sum();
            request.setAttribute(TAKEN, limit.acquire((int) Math.ceilDiv(bytes, MB)));
        }
        return true;
    }

    @Override
    public void afterCompletion(
            HttpServletRequest request, HttpServletResponse response, Object handler, Exception failure) {
        if (request.getAttribute(TAKEN) instanceof Integer taken) {
            request.removeAttribute(TAKEN);
            limit.release(taken);
        }
    }
}
