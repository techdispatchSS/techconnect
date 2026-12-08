package silver.solutions.techconnect.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import silver.solutions.techconnect.entity.DispatchResponse;
import silver.solutions.techconnect.entity.DispatchResponseStatus;
import silver.solutions.techconnect.entity.Incident;
import silver.solutions.techconnect.entity.IncidentPriority;
import silver.solutions.techconnect.entity.IncidentStatus;
import silver.solutions.techconnect.entity.TechnicianStatus;
import silver.solutions.techconnect.entity.User;

/** The dispatch list's track record: offers a technician accepted lift them, declines don't. */
class TechnicianTrackRecordIntegrationTest extends AbstractDispatchIntegrationTest {

    @Test
    void aTechnicianWhoAcceptsOffersRanksAboveOneWhoDeclinesThem() throws Exception {
        String token = controllerToken();
        User accepter = technician("accepter", TechnicianStatus.AVAILABLE);
        User decliner = technician("decliner", TechnicianStatus.AVAILABLE);
        User newcomer = technician("newcomer", TechnicianStatus.AVAILABLE);

        for (int i = 0; i < 3; i++) {
            Incident past = incident("Track record " + i, IncidentStatus.NEW, IncidentPriority.MEDIUM);
            UUID dispatchId = dispatch(token, past, "BROADCAST", accepter, decliner);
            answer(dispatchId, accepter, DispatchResponseStatus.ACCEPTED);
            answer(dispatchId, decliner, DispatchResponseStatus.DECLINED);
        }

        Incident now = incident("Track record now", IncidentStatus.NEW, IncidentPriority.MEDIUM);
        String body = mvc.perform(get("/v1/controller/incidents/{id}/technicians", now.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> a = candidate(body, accepter);
        Map<String, Object> d = candidate(body, decliner);
        Map<String, Object> n = candidate(body, newcomer);

        assertThat(a.get("acceptRatePercent")).isEqualTo(100.0);
        assertThat(d.get("acceptRatePercent")).isEqualTo(0.0);
        assertThat(n.get("acceptRatePercent")).isNull();

        assertThat(trackRecord(a)).isEqualTo(10);
        assertThat(trackRecord(d)).isZero();
        assertThat(trackRecord(n)).isEqualTo(5);
        assertThat((int) a.get("score")).isGreaterThan((int) n.get("score"));
        assertThat((int) n.get("score")).isGreaterThan((int) d.get("score"));

        List<String> order = JsonPath.read(body, "$[*].id");
        assertThat(order.indexOf(accepter.getId().toString()))
                .isLessThan(order.indexOf(newcomer.getId().toString()));
        assertThat(order.indexOf(newcomer.getId().toString()))
                .isLessThan(order.indexOf(decliner.getId().toString()));
    }

    private void answer(UUID dispatchId, User technician, DispatchResponseStatus answer) {
        DispatchResponse response = dispatchResponses
                .findByDispatchIdAndTechnicianId(dispatchId, technician.getId()).orElseThrow();
        response.setResponse(answer);
        response.setRespondedAt(Instant.now());
        dispatchResponses.save(response);
    }

    private static Map<String, Object> candidate(String body, User technician) {
        List<Map<String, Object>> match = JsonPath.read(body, "$[?(@.id == '" + technician.getId() + "')]");
        assertThat(match).hasSize(1);
        return match.getFirst();
    }

    @SuppressWarnings("unchecked")
    private static int trackRecord(Map<String, Object> candidate) {
        return (int) ((Map<String, Object>) candidate.get("scoreBreakdown")).get("trackRecord");
    }
}
