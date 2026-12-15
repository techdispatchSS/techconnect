package silver.solutions.techconnect.controller;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import silver.solutions.techconnect.dto.response.technician.TechnicianDocumentResponse;
import silver.solutions.techconnect.dto.response.technician.TechnicianDocumentResponse.Source;
import silver.solutions.techconnect.entity.DocumentKind;
import silver.solutions.techconnect.security.AuthenticatedUser;
import silver.solutions.techconnect.service.TechnicianDocumentService;

/** The signed-in technician's documents (#92): the list, uploads and renewals, and their files. */
@RestController
@RequestMapping("/v1/technician/documents")
public class TechnicianDocumentController {

    private final TechnicianDocumentService documents;

    public TechnicianDocumentController(TechnicianDocumentService documents) {
        this.documents = documents;
    }

    @GetMapping
    public List<TechnicianDocumentResponse> mine(@AuthenticationPrincipal AuthenticatedUser principal) {
        return documents.mine(principal.id());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<TechnicianDocumentResponse> upload(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestPart("file") MultipartFile file,
            @RequestParam DocumentKind kind,
            @RequestParam String title,
            @RequestParam(required = false) String manufacturer,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate expiresOn,
            @RequestParam(required = false) UUID replacesId,
            @RequestParam(required = false) UUID replacesApplicationDocumentId) {
        TechnicianDocumentResponse saved = documents.upload(principal.id(), new TechnicianDocumentService.Upload(
                kind, title, manufacturer, expiresOn, replacesId, replacesApplicationDocumentId), file);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    /**
     * One of their files. Like an applicant's, never rendered in the page: always a download, the
     * type is not sniffable, and a sandbox CSP stops anything in it from running.
     */
    @GetMapping("/{source}/{id}/file")
    public ResponseEntity<byte[]> file(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Source source,
            @PathVariable UUID id) {
        TechnicianDocumentService.FileContent content = documents.file(principal.id(), source, id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.contentType()))
                .contentLength(content.bytes().length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(content.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .cacheControl(CacheControl.noStore())
                .body(content.bytes());
    }
}
