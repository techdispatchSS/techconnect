package silver.solutions.techconnect.service;

import java.io.IOException;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import silver.solutions.techconnect.entity.Job;
import silver.solutions.techconnect.entity.JobPhoto;
import silver.solutions.techconnect.entity.JobStatus;
import silver.solutions.techconnect.entity.PhotoPhase;
import silver.solutions.techconnect.exception.ApiException;
import silver.solutions.techconnect.repository.JobPhotoRepository;
import silver.solutions.techconnect.repository.JobRepository;
import silver.solutions.techconnect.security.UploadInspector;

/**
 * Proof of work on the job card: the technician's before and after photos, and the customer's
 * finger signature. They live in their own private bucket ({@link JobEvidenceStorage}), one folder
 * per job under the month it was accepted ({@code jobs/2026/12/<job id>/before-<random>.jpg}), so
 * the bucket can be browsed by date and lifecycle rules can work by age. They are only ever
 * streamed through an authenticated endpoint.
 */
@Service
public class JobProofService {

    /** The job card needs at least one photo from before the work and one from after it. */
    public static final int REQUIRED_PER_PHASE = 1;
    /** And takes at most two of each: enough for a second angle, not a photo shoot. */
    public static final int MAX_PER_PHASE = 2;
    /** Part photos are optional, one a replaced part, so a few more are allowed. */
    public static final int MAX_PART_PHOTOS = 5;

    static final long MAX_PHOTO_BYTES = 10L * 1024 * 1024;
    static final long MAX_SIGNATURE_BYTES = 1024L * 1024;

    /** Once on site, until the report goes in. A late "before" photo is kept but marked. */
    private static final Set<JobStatus> BEFORE_ALLOWED = EnumSet.of(
            JobStatus.ON_SITE, JobStatus.WORK_STARTED, JobStatus.ON_HOLD,
            JobStatus.WORK_RESUMED, JobStatus.COMPLETE);

    private static final Set<JobStatus> AFTER_ALLOWED = EnumSet.of(JobStatus.COMPLETE);

    private final JobRepository jobs;
    private final JobPhotoRepository photos;
    private final JobEvidenceStorage storage;
    private final UploadInspector inspector;

    public JobProofService(
            JobRepository jobs, JobPhotoRepository photos, JobEvidenceStorage storage, UploadInspector inspector) {
        this.jobs = jobs;
        this.photos = photos;
        this.storage = storage;
        this.inspector = inspector;
    }

    /** A photo of the site, as the technician who holds the job. */
    @Transactional
    public JobPhoto addPhoto(UUID jobId, UUID technicianId, PhotoPhase phase, MultipartFile file) {
        if (phase == null) {
            throw ApiException.badRequest("Say whether the photo is from before or after the work, or of a part.");
        }
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("Attach a photo.");
        }
        Job job = lockHeld(jobId, technicianId);
        // A replaced part's serial plate (#89) can be photographed whenever it comes out.
        Set<JobStatus> allowed = phase == PhotoPhase.AFTER ? AFTER_ALLOWED : BEFORE_ALLOWED;
        if (!allowed.contains(job.getStatus())) {
            throw ApiException.conflict(switch (phase) {
                case BEFORE -> "Before photos can be added once you are on site.";
                case PART -> "Part photos can be added once you are on site.";
                case AFTER -> "After photos can be added once the work is complete.";
            });
        }
        int max = phase == PhotoPhase.PART ? MAX_PART_PHOTOS : MAX_PER_PHASE;
        if (photos.countByJobIdAndPhase(jobId, phase) >= max) {
            throw ApiException.conflict("There are already " + max + " "
                    + (phase == PhotoPhase.PART ? "part" : phase.name().toLowerCase())
                    + " photos. Remove one to add another.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw ApiException.badRequest("The photo could not be read. Try again.");
        }
        UploadInspector.Inspected inspected =
                inspector.inspect(file.getOriginalFilename(), file.getContentType(), bytes, MAX_PHOTO_BYTES);
        requireImage(inspected, "The photo");

        String key = evidenceKey(job, phase.name().toLowerCase(Locale.ROOT), inspected.extension());
        storage.put(key, bytes, inspected.contentType());
        try {
            JobPhoto photo = new JobPhoto();
            photo.setJobId(jobId);
            photo.setPhase(phase);
            photo.setJobStatus(job.getStatus());
            photo.setContentType(inspected.contentType());
            photo.setSizeBytes(inspected.sizeBytes());
            photo.setSha256(inspected.sha256());
            photo.setStorageKey(key);
            photo.setUploadedBy(technicianId);
            return photos.save(photo);
        } catch (RuntimeException e) {
            storage.delete(key);
            throw e;
        }
    }

    /** Takes a photo back off the card, until the report is submitted or the job is taken off them. */
    @Transactional
    public void removePhoto(UUID jobId, UUID technicianId, UUID photoId) {
        Job job = lockHeld(jobId, technicianId);
        if (job.getStatus() == JobStatus.SUBMITTED || job.getStatus() == JobStatus.CLOSED) {
            throw ApiException.conflict("The job card has been submitted; its photos can no longer change.");
        }
        if (job.getStatus() == JobStatus.CANCELLED) {
            throw ApiException.conflict("This job was taken off you; its photos can no longer change.");
        }
        JobPhoto photo = photos.findById(photoId)
                .filter(p -> p.getJobId().equals(jobId))
                .orElseThrow(() -> ApiException.notFound("Photo not found"));
        photos.delete(photo);
        storage.delete(photo.getStorageKey());
    }

    private static String photoCount(int n) {
        return n + (n == 1 ? " photo" : " photos");
    }

    /** Fails unless the job has the photos the card asks for. */
    void requirePhotos(UUID jobId) {
        long before = photos.countByJobIdAndPhase(jobId, PhotoPhase.BEFORE);
        long after = photos.countByJobIdAndPhase(jobId, PhotoPhase.AFTER);
        if (before < REQUIRED_PER_PHASE || after < REQUIRED_PER_PHASE) {
            throw ApiException.badRequest("Add at least " + photoCount(REQUIRED_PER_PHASE)
                    + " from before the work and " + REQUIRED_PER_PHASE + " from after it (you have "
                    + before + " before and " + after + " after).");
        }
    }

    /**
     * Checks and stores the customer's signature, returning its storage key. Accepts plain base64
     * or a {@code data:image/png;base64,} URL, which is what a canvas hands over.
     */
    String storeSignature(Job job, String signaturePng) {
        String data = signaturePng.strip();
        int comma = data.indexOf(',');
        if (data.startsWith("data:")) {
            if (comma < 0 || !data.substring(0, comma).equalsIgnoreCase("data:image/png;base64")) {
                throw ApiException.badRequest("The signature must be a PNG image.");
            }
            data = data.substring(comma + 1);
        }
        byte[] bytes;
        try {
            bytes = Base64.getMimeDecoder().decode(data);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("The signature could not be read. Ask the customer to sign again.");
        }
        UploadInspector.Inspected inspected =
                inspector.inspect("signature.png", "image/png", bytes, MAX_SIGNATURE_BYTES);
        if (!"image/png".equals(inspected.contentType())) {
            throw ApiException.badRequest("The signature must be a PNG image.");
        }
        String key = evidenceKey(job, "signature", "png");
        storage.put(key, bytes, inspected.contentType());
        return key;
    }

    /**
     * Where a job's photo or signature is stored: the job's own folder, under the year and month
     * (UTC) it was accepted, so every file of a job stays together even if the work runs into the
     * next month. The random part keeps keys unguessable and lets a photo be replaced.
     */
    static String evidenceKey(Job job, String kind, String extension) {
        ZonedDateTime accepted = job.getCreatedAt().atZone(ZoneOffset.UTC);
        return String.format(Locale.ROOT, "jobs/%04d/%02d/%s/%s-%s.%s",
                accepted.getYear(), accepted.getMonthValue(), job.getId(), kind, UUID.randomUUID(), extension);
    }

    /** Undoes {@link #storeSignature} when the rest of the submission fails. */
    void discardSignature(String key) {
        storage.delete(key);
    }

    // --- reads --------------------------------------------------------------------------------

    /** A photo's bytes. {@code technicianId} null means the caller is a controller. */
    @Transactional(readOnly = true)
    public Image photo(UUID jobId, UUID photoId, UUID technicianId) {
        Job job = find(jobId, technicianId);
        JobPhoto photo = photos.findById(photoId)
                .filter(p -> p.getJobId().equals(job.getId()))
                .orElseThrow(() -> ApiException.notFound("Photo not found"));
        return new Image(storage.get(photo.getStorageKey()), photo.getContentType());
    }

    /** The customer's signature. {@code technicianId} null means the caller is a controller. */
    @Transactional(readOnly = true)
    public Image signature(UUID jobId, UUID technicianId) {
        Job job = find(jobId, technicianId);
        if (job.getSignOffSignatureKey() == null) {
            throw ApiException.notFound("This job has no signature.");
        }
        return new Image(storage.get(job.getSignOffSignatureKey()), "image/png");
    }

    public record Image(byte[] bytes, String contentType) {}

    // --- internals ----------------------------------------------------------------------------

    private Job find(UUID jobId, UUID technicianId) {
        Job job = jobs.findById(jobId).orElseThrow(() -> ApiException.notFound("Job not found"));
        if (technicianId != null && !job.getTechnicianId().equals(technicianId)) {
            throw ApiException.notFound("Job not found");
        }
        return job;
    }

    private Job lockHeld(UUID jobId, UUID technicianId) {
        Job job = jobs.findByIdForUpdate(jobId).orElseThrow(() -> ApiException.notFound("Job not found"));
        if (!job.getTechnicianId().equals(technicianId)) {
            throw ApiException.notFound("Job not found");
        }
        return job;
    }

    private static void requireImage(UploadInspector.Inspected inspected, String what) {
        if (!inspected.contentType().startsWith("image/")) {
            throw ApiException.badRequest(what + " must be a JPG or PNG image.");
        }
    }
}
