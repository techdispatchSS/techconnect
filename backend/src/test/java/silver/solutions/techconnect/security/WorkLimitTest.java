package silver.solutions.techconnect.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockMultipartHttpServletRequest;
import silver.solutions.techconnect.exception.ApiException;

class WorkLimitTest {

    private final WorkLimit limit = new WorkLimit(2, Duration.ofMillis(50), "Busy, try again.");

    @Test
    void workBeyondTheLimitIsToldToTryAgainAndNextTimeGetsIn() {
        int taken = limit.acquire(2);

        assertThatThrownBy(() -> limit.run(() -> "never"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(e.getMessage()).isEqualTo("Busy, try again.");
                });

        limit.release(taken);
        assertThat(limit.run(() -> "done")).isEqualTo("done");
    }

    @Test
    void workThatFailsGivesItsPlaceBack() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> limit.run(() -> {
                throw new IllegalStateException("broken");
            })).isInstanceOf(IllegalStateException.class);
        }
        assertThat(limit.acquire(2)).isEqualTo(2);
    }

    @Test
    void somethingBiggerThanTheWholeLimitStillGetsItsTurn() {
        assertThat(limit.acquire(100)).isEqualTo(2);
    }

    @Test
    void uploadsTakeTheirSizeAndGiveItBack() {
        UploadLimit uploads = new UploadLimit(limit);
        var response = new MockHttpServletResponse();
        var first = upload(1_500_000);

        assertThat(uploads.preHandle(first, response, this)).isTrue();
        assertThatThrownBy(() -> uploads.preHandle(upload(10), response, this)).isInstanceOf(ApiException.class);
        assertThat(uploads.preHandle(new MockHttpServletRequest(), response, this)).isTrue();

        uploads.afterCompletion(first, response, this, null);
        uploads.afterCompletion(first, response, this, null);
        assertThat(uploads.preHandle(upload(10), response, this)).isTrue();
        assertThat(uploads.preHandle(upload(10), response, this)).isTrue();
        assertThatThrownBy(() -> uploads.preHandle(upload(10), response, this)).isInstanceOf(ApiException.class);
    }

    private static MockMultipartHttpServletRequest upload(int bytes) {
        var request = new MockMultipartHttpServletRequest();
        request.addFile(new MockMultipartFile("file", "a.png", "image/png", new byte[bytes]));
        return request;
    }
}
