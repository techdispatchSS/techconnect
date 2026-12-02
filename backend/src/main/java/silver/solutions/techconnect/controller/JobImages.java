package silver.solutions.techconnect.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import silver.solutions.techconnect.service.JobProofService;

/** How a job photo or signature goes out: the detected type, never cached by anyone else. */
final class JobImages {

    private JobImages() {}

    static ResponseEntity<byte[]> response(JobProofService.Image image) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(image.contentType()))
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header("Content-Disposition", "inline")
                .body(image.bytes());
    }
}
