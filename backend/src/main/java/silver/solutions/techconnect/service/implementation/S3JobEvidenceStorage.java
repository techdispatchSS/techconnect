package silver.solutions.techconnect.service.implementation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import silver.solutions.techconnect.config.TechConnectProperties;
import silver.solutions.techconnect.service.JobEvidenceStorage;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Job photos and signatures in their own S3 bucket ({@code AWS_JOB_EVIDENCE_BUCKET}), so they can
 * have their own retention, lifecycle and access rules. Until that bucket is configured they go
 * in the documents bucket, so nothing breaks while AWS catches up.
 */
@Service
public class S3JobEvidenceStorage implements JobEvidenceStorage {

    private static final Logger log = LoggerFactory.getLogger(S3JobEvidenceStorage.class);

    private final S3DocumentStorage store;

    public S3JobEvidenceStorage(S3Client s3, TechConnectProperties properties) {
        String own = properties.aws().jobEvidenceBucket();
        boolean configured = own != null && !own.isBlank();
        this.store = new S3DocumentStorage(s3, configured ? own : properties.aws().documentsBucket());
        if (configured) {
            log.info("Job photos and signatures go to bucket {}", store.bucket());
        } else {
            log.warn("AWS_JOB_EVIDENCE_BUCKET is not set: job photos and signatures go to the "
                    + "documents bucket {}", store.bucket());
        }
    }

    String bucket() {
        return store.bucket();
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        store.put(key, content, contentType);
    }

    @Override
    public byte[] get(String key) {
        return store.get(key);
    }

    @Override
    public void delete(String key) {
        store.delete(key);
    }
}
