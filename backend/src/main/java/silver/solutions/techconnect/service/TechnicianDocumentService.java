package silver.solutions.techconnect.service;

import java.io.IOException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import silver.solutions.techconnect.config.TechConnectProperties;
import silver.solutions.techconnect.dto.response.common.ExpiringDocumentResponse;
import silver.solutions.techconnect.dto.response.technician.TechnicianDocumentResponse;
import silver.solutions.techconnect.dto.response.technician.TechnicianDocumentResponse.ExpiryState;
import silver.solutions.techconnect.dto.response.technician.TechnicianDocumentResponse.Source;
import silver.solutions.techconnect.entity.ApplicationDocument;
import silver.solutions.techconnect.entity.DocumentKind;
import silver.solutions.techconnect.entity.TechnicianAlertType;
import silver.solutions.techconnect.entity.TechnicianDocument;
import silver.solutions.techconnect.entity.User;
import silver.solutions.techconnect.entity.UserRole;
import silver.solutions.techconnect.exception.ApiException;
import silver.solutions.techconnect.repository.ApplicationDocumentRepository;
import silver.solutions.techconnect.repository.TechnicianApplicationRepository;
import silver.solutions.techconnect.repository.TechnicianDocumentRepository;
import silver.solutions.techconnect.repository.UserRepository;
import silver.solutions.techconnect.security.UploadInspector;
import silver.solutions.techconnect.security.UploadInspector.Inspected;
import silver.solutions.techconnect.util.Strings;

/**
 * A technician's documents after they join (#92): what they sent with their application, and
 * what they upload since (renewed IDs, trade and OEM certifications), each with an optional
 * expiry date. They are reminded 30 and 7 days before one expires, by email and alert, and the
 * controller and manager see what has expired or is about to.
 *
 * <p>Uploads go through the same checks as an application's ({@link UploadInspector}: the bytes
 * decide the type, PDFs with active content are refused) into the same private bucket.
 */
@Service
public class TechnicianDocumentService {

    private static final Logger log = LoggerFactory.getLogger(TechnicianDocumentService.class);

    /** A document this close to its expiry is "expiring", and gets the first reminder. */
    public static final int EXPIRING_DAYS = 30;
    /** The second, last reminder. */
    public static final int FINAL_REMINDER_DAYS = 7;
    /** Far more than anyone needs; there so one account can't fill the bucket. */
    static final int MAX_CURRENT = 50;
    /** Renewals don't add to the current ones, so uploads are limited by the day as well. */
    static final int MAX_PER_DAY = 20;
    /** Whose "today" it is when the technician's own zone is not known yet. */
    static final ZoneId DEFAULT_ZONE = ZoneId.of("Africa/Johannesburg");

    private final TechnicianDocumentRepository documents;
    private final ApplicationDocumentRepository applicationDocuments;
    private final TechnicianApplicationRepository applications;
    private final UserRepository users;
    private final DocumentStorage storage;
    private final UploadInspector inspector;
    private final TechConnectProperties properties;
    private final TechnicianAlertService alerts;
    private final NotificationService notifications;
    private final TransactionTemplate transaction;

    public TechnicianDocumentService(
            TechnicianDocumentRepository documents,
            ApplicationDocumentRepository applicationDocuments,
            TechnicianApplicationRepository applications,
            UserRepository users,
            DocumentStorage storage,
            UploadInspector inspector,
            TechConnectProperties properties,
            TechnicianAlertService alerts,
            NotificationService notifications,
            TransactionTemplate transaction) {
        this.documents = documents;
        this.applicationDocuments = applicationDocuments;
        this.applications = applications;
        this.users = users;
        this.storage = storage;
        this.inspector = inspector;
        this.properties = properties;
        this.alerts = alerts;
        this.notifications = notifications;
        this.transaction = transaction;
    }

    /** What the technician says about a file they upload. */
    public record Upload(
            DocumentKind kind,
            String title,
            String manufacturer,
            LocalDate expiresOn,
            UUID replacesId,
            UUID replacesApplicationDocumentId) {}

    public record FileContent(String filename, String contentType, byte[] bytes) {}

    // --- the technician's own -------------------------------------------------------------------

    /** Their current documents: expired and expiring first, then the rest, newest first. */
    @Transactional(readOnly = true)
    public List<TechnicianDocumentResponse> mine(UUID technicianId) {
        LocalDate today = today(technicianId);
        List<TechnicianDocumentResponse> shown = new ArrayList<>();
        documents.findByTechnicianIdOrderByCreatedAtDesc(technicianId).stream()
                .filter(d -> d.getReplacedAt() == null)
                .forEach(d -> shown.add(toResponse(d, today)));
        Set<UUID> renewed = new HashSet<>(documents.replacedApplicationDocuments(technicianId));
        applicationDocumentsOf(technicianId).stream()
                .filter(d -> !renewed.contains(d.getId()))
                .sorted(Comparator.comparing(ApplicationDocument::getCreatedAt).reversed())
                .forEach(d -> shown.add(toResponse(d)));
        shown.sort(Comparator.comparingInt((TechnicianDocumentResponse d) -> urgency(d.state())));
        return shown;
    }

    /**
     * Adds a document, or a renewal of one they have. The file is stored first and removed again
     * if the row cannot be saved, so nothing is left in the bucket that no row points at.
     */
    public TechnicianDocumentResponse upload(UUID technicianId, Upload upload, MultipartFile file) {
        DocumentKind kind = upload.kind();
        if (kind == null || kind == DocumentKind.QUALIFICATION) {
            throw ApiException.badRequest("Choose what kind of document this is.");
        }
        String title = Strings.blankToNull(Strings.cleanText(upload.title()));
        if (title == null) {
            throw ApiException.badRequest("Give the document a name.");
        }
        if (title.length() > 255) {
            throw ApiException.badRequest("Keep the name under 255 characters.");
        }
        String manufacturer = Strings.blankToNull(Strings.cleanText(upload.manufacturer()));
        if (manufacturer != null && manufacturer.length() > 255) {
            throw ApiException.badRequest("Keep the manufacturer under 255 characters.");
        }
        if (upload.expiresOn() != null && upload.expiresOn().isBefore(today(technicianId))) {
            throw ApiException.badRequest("That expiry date has already passed. Upload the renewed document.");
        }
        if (upload.replacesId() != null && upload.replacesApplicationDocumentId() != null) {
            throw ApiException.badRequest("A document can only renew one other.");
        }
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("Choose the file to upload.");
        }
        requireRoom(technicianId, upload);
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw ApiException.badRequest("The file could not be read.");
        }
        Inspected info = inspector.inspect(file.getOriginalFilename(), file.getContentType(), bytes,
                properties.applications().maxFileSize().toBytes());
        // Checked before the upload, so a bad renewal costs no storage. Checked again under the
        // transaction below, as the document may have been renewed in between.
        requireRenewable(technicianId, upload);

        // Random, unguessable, and says nothing about the technician or the filename.
        String key = "technicians/" + UUID.randomUUID();
        storage.put(key, bytes, info.contentType());
        try {
            TechnicianDocument saved = transaction.execute(status -> {
                // One upload at a time per technician, so several at once can't slip past the limit.
                users.lockById(technicianId);
                requireRenewable(technicianId, upload);
                requireRoom(technicianId, upload);
                TechnicianDocument document = new TechnicianDocument();
                document.setTechnicianId(technicianId);
                document.setKind(kind);
                document.setTitle(title);
                document.setManufacturer(manufacturer);
                document.setExpiresOn(upload.expiresOn());
                document.setOriginalFilename(info.safeFilename());
                document.setContentType(info.contentType());
                document.setSizeBytes(info.sizeBytes());
                document.setSha256(info.sha256());
                document.setStorageKey(key);
                document.setReplacesDocumentId(upload.replacesId());
                document.setReplacesApplicationDocumentId(upload.replacesApplicationDocumentId());
                if (upload.replacesId() != null) {
                    documents.findById(upload.replacesId()).ifPresent(old -> {
                        old.setReplacedAt(Instant.now());
                        documents.save(old);
                    });
                }
                return documents.save(document);
            });
            log.info("Technician {} uploaded document {} ({})", technicianId, saved.getId(), kind);
            return toResponse(saved, today(technicianId));
        } catch (RuntimeException e) {
            try {
                storage.delete(key);
            } catch (RuntimeException cleanup) {
                log.warn("Could not remove the upload {} after a failed save", key, cleanup);
            }
            throw e;
        }
    }

    /** One of their own files, uploaded or from their application. Anyone else's is "not found". */
    @Transactional(readOnly = true)
    public FileContent file(UUID technicianId, Source source, UUID id) {
        if (source == Source.APPLICATION) {
            ApplicationDocument document = applicationDocumentsOf(technicianId).stream()
                    .filter(d -> d.getId().equals(id))
                    .findFirst()
                    .orElseThrow(() -> ApiException.notFound("Document not found"));
            return new FileContent(document.getOriginalFilename(), document.getContentType(),
                    storage.get(document.getStorageKey()));
        }
        TechnicianDocument document = documents.findById(id)
                .filter(d -> d.getTechnicianId().equals(technicianId))
                .orElseThrow(() -> ApiException.notFound("Document not found"));
        return new FileContent(document.getOriginalFilename(), document.getContentType(),
                storage.get(document.getStorageKey()));
    }

    // --- for the controller and the manager ---------------------------------------------------

    /**
     * Every technician's current documents that have expired or expire within
     * {@link #EXPIRING_DAYS}: expired first, then soonest. Technicians who have left are not listed.
     */
    @Transactional(readOnly = true)
    public List<ExpiringDocumentResponse> expiring() {
        LocalDate today = LocalDate.now(DEFAULT_ZONE);
        List<TechnicianDocument> found = documents.currentExpiringBy(today.plusDays(EXPIRING_DAYS));
        Map<UUID, User> people = users.findAllById(
                        found.stream().map(TechnicianDocument::getTechnicianId).collect(Collectors.toSet()))
                .stream()
                .filter(u -> u.getRole() == UserRole.TECHNICIAN && u.isActive())
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return found.stream()
                .filter(d -> people.containsKey(d.getTechnicianId()))
                .map(d -> {
                    long daysLeft = ChronoUnit.DAYS.between(today, d.getExpiresOn());
                    return new ExpiringDocumentResponse(d.getId(), d.getTechnicianId(),
                            people.get(d.getTechnicianId()).getName(), d.getKind(), d.getTitle(),
                            d.getManufacturer(), d.getExpiresOn(), daysLeft, daysLeft < 0);
                })
                .toList();
    }

    // --- reminders ------------------------------------------------------------------------------

    @Scheduled(
            fixedDelayString = "${techconnect.documents.reminder-sweep-interval:PT1H}",
            initialDelayString = "${techconnect.documents.reminder-sweep-initial-delay:PT2M}")
    public void sweep() {
        try {
            remind();
        } catch (RuntimeException e) {
            log.warn("Document expiry reminders failed; will try again at the next sweep", e);
        }
    }

    /**
     * Sends whatever reminders are due: the first once a document is within 30 days of expiry,
     * the last within 7. Each is claimed in the database before it is sent, so however many
     * instances sweep at once, a technician hears about each document twice at most. A document
     * uploaded with less than 7 days left gets only the last one. Returns how many were sent.
     */
    public int remind() {
        LocalDate latest = LocalDate.now(DEFAULT_ZONE).plusDays(EXPIRING_DAYS + 1);
        int sent = 0;
        for (TechnicianDocument document : documents.currentExpiringBy(latest)) {
            User technician = users.findById(document.getTechnicianId())
                    .filter(User::isActive)
                    .orElse(null);
            if (technician == null) {
                continue;
            }
            long daysLeft = ChronoUnit.DAYS.between(today(technician), document.getExpiresOn());
            if (daysLeft < 0 || daysLeft > EXPIRING_DAYS) {
                continue;
            }
            boolean last = daysLeft <= FINAL_REMINDER_DAYS;
            if (last ? document.getReminded7At() != null : document.getReminded30At() != null) {
                continue;
            }
            Boolean claimed = transaction.execute(status -> {
                Instant now = Instant.now();
                int rows = last
                        ? documents.claimSevenDayReminder(document.getId(), now)
                        : documents.claimThirtyDayReminder(document.getId(), now);
                if (rows == 0) {
                    return false;
                }
                alerts.raise(new TechnicianAlertService.Alert(
                        technician.getId(), TechnicianAlertType.DOCUMENT_EXPIRING,
                        document.getTitle() + " expires " + inDays(daysLeft),
                        "Your " + document.getTitle() + " expires on " + document.getExpiresOn()
                                + ". Upload the renewed one under My documents.",
                        null, document.getId(), null));
                return true;
            });
            if (Boolean.TRUE.equals(claimed)) {
                notifications.sendDocumentExpiring(technician, document.getTitle(), document.getExpiresOn(), daysLeft);
                sent++;
            }
        }
        if (sent > 0) {
            log.info("Sent {} document expiry reminder(s)", sent);
        }
        return sent;
    }

    // --- internals ------------------------------------------------------------------------------

    /** The renewal must be of one of their own current documents. */
    private void requireRenewable(UUID technicianId, Upload upload) {
        if (upload.replacesId() != null) {
            TechnicianDocument old = documents.findById(upload.replacesId())
                    .filter(d -> d.getTechnicianId().equals(technicianId))
                    .orElseThrow(() -> ApiException.badRequest("The document being renewed was not found."));
            if (old.getReplacedAt() != null) {
                throw ApiException.conflict("That document has already been renewed.");
            }
        }
        if (upload.replacesApplicationDocumentId() != null) {
            boolean theirs = applicationDocumentsOf(technicianId).stream()
                    .anyMatch(d -> d.getId().equals(upload.replacesApplicationDocumentId()));
            if (!theirs) {
                throw ApiException.badRequest("The document being renewed was not found.");
            }
            if (documents.replacedApplicationDocuments(technicianId).contains(upload.replacesApplicationDocumentId())) {
                throw ApiException.conflict("That document has already been renewed.");
            }
        }
    }

    private void requireRoom(UUID technicianId, Upload upload) {
        Instant yesterday = Instant.now().minus(1, ChronoUnit.DAYS);
        if (documents.countByTechnicianIdAndCreatedAtAfter(technicianId, yesterday) >= MAX_PER_DAY) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "You can upload " + MAX_PER_DAY + " documents a day. Please try again tomorrow.");
        }
        if (upload.replacesId() == null
                && documents.countByTechnicianIdAndReplacedAtIsNull(technicianId) >= MAX_CURRENT) {
            throw ApiException.conflict("You already have " + MAX_CURRENT
                    + " documents. Renew one of those instead of adding another.");
        }
    }

    private List<ApplicationDocument> applicationDocumentsOf(UUID technicianId) {
        return applications.findByUserId(technicianId)
                .map(a -> applicationDocuments.findByApplicationIdOrderByCreatedAtAsc(a.getId()))
                .orElse(List.of());
    }

    private LocalDate today(UUID technicianId) {
        return users.findById(technicianId).map(this::today).orElse(LocalDate.now(DEFAULT_ZONE));
    }

    private LocalDate today(User user) {
        return LocalDate.now(zoneOf(user));
    }

    static ZoneId zoneOf(User user) {
        if (user.getTimeZone() == null || user.getTimeZone().isBlank()) {
            return DEFAULT_ZONE;
        }
        try {
            return ZoneId.of(user.getTimeZone().trim());
        } catch (DateTimeException e) {
            return DEFAULT_ZONE;
        }
    }

    private static String inDays(long daysLeft) {
        return daysLeft == 0 ? "today" : daysLeft == 1 ? "tomorrow" : "in " + daysLeft + " days";
    }

    private static int urgency(ExpiryState state) {
        return switch (state) {
            case EXPIRED -> 0;
            case EXPIRING -> 1;
            case VALID, NO_EXPIRY -> 2;
        };
    }

    private static TechnicianDocumentResponse toResponse(TechnicianDocument d, LocalDate today) {
        Long daysLeft = d.getExpiresOn() == null ? null : ChronoUnit.DAYS.between(today, d.getExpiresOn());
        return new TechnicianDocumentResponse(d.getId(), Source.UPLOADED, d.getKind(), d.getTitle(),
                d.getManufacturer(), d.getExpiresOn(), daysLeft, stateOf(daysLeft), d.getOriginalFilename(),
                d.getContentType(), d.getSizeBytes(), d.getCreatedAt());
    }

    private static TechnicianDocumentResponse toResponse(ApplicationDocument d) {
        return new TechnicianDocumentResponse(d.getId(), Source.APPLICATION, d.getKind(), d.getTitle(),
                null, null, null, ExpiryState.NO_EXPIRY, d.getOriginalFilename(), d.getContentType(),
                d.getSizeBytes(), d.getCreatedAt());
    }

    static ExpiryState stateOf(Long daysLeft) {
        if (daysLeft == null) {
            return ExpiryState.NO_EXPIRY;
        }
        if (daysLeft < 0) {
            return ExpiryState.EXPIRED;
        }
        return daysLeft <= EXPIRING_DAYS ? ExpiryState.EXPIRING : ExpiryState.VALID;
    }
}
