package silver.solutions.techconnect.service.implementation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import silver.solutions.techconnect.config.TechConnectProperties;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

/** Which bucket job photos and signatures go to. */
class S3JobEvidenceStorageTest {

    private final S3Client s3 = mock(S3Client.class);

    private S3JobEvidenceStorage storage(String evidenceBucket) {
        return new S3JobEvidenceStorage(s3, new TechConnectProperties(
                null, null, null, null, null, null,
                new TechConnectProperties.Aws("eu-west-1", "", "tc-documents-techs", evidenceBucket),
                null, null, null));
    }

    @Test
    void usesItsOwnBucketWhenOneIsConfigured() {
        S3JobEvidenceStorage storage = storage("tc-job-evidence");
        var request = ArgumentCaptor.forClass(PutObjectRequest.class);

        storage.put("jobs/2026/12/j/before-x.jpg", new byte[] {1}, "image/jpeg");

        verify(s3).putObject(request.capture(), any(RequestBody.class));
        assertThat(request.getValue().bucket()).isEqualTo("tc-job-evidence");
    }

    @Test
    void takesTheBucketsArnAsWellAsItsName() {
        assertThat(storage("arn:aws:s3:::tc-job-evidence").bucket()).isEqualTo("tc-job-evidence");
    }

    @Test
    void sharesTheDocumentsBucketUntilItHasItsOwn() {
        assertThat(storage("").bucket()).isEqualTo("tc-documents-techs");
        assertThat(storage(null).bucket()).isEqualTo("tc-documents-techs");
    }
}
