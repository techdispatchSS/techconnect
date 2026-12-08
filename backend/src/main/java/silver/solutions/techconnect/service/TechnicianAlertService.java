package silver.solutions.techconnect.service;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import silver.solutions.techconnect.dto.response.technician.TechnicianAlertsResponse;
import silver.solutions.techconnect.entity.TechnicianAlert;
import silver.solutions.techconnect.entity.TechnicianAlertType;
import silver.solutions.techconnect.repository.TechnicianAlertRepository;
import silver.solutions.techconnect.util.Strings;

/**
 * Tells a technician something that needs their attention (#93): a job taken off them or
 * changed, a note from the controller, a document about to expire (#92). Every alert is kept for
 * the in-app list, and goes to their phone too if they turned alerts on.
 */
@Service
public class TechnicianAlertService {

    /** How many alerts the in-app list shows. */
    static final int RECENT = 50;

    private final TechnicianAlertRepository alerts;
    private final PushService push;
    private final RealtimeEvents realtime;

    public TechnicianAlertService(TechnicianAlertRepository alerts, PushService push, RealtimeEvents realtime) {
        this.alerts = alerts;
        this.push = push;
        this.realtime = realtime;
    }

    /** Who it is for and what it says. {@code jobId}, {@code documentId} and {@code sentBy} may be null. */
    public record Alert(
            UUID technicianId,
            TechnicianAlertType type,
            String title,
            String body,
            UUID jobId,
            UUID documentId,
            UUID sentBy) {}

    /**
     * Records the alert in the caller's transaction; the push and the nudge to any open app go
     * once it commits, so nobody is told about something that was rolled back.
     */
    @Transactional
    public TechnicianAlert raise(Alert alert) {
        TechnicianAlert row = new TechnicianAlert();
        row.setTechnicianId(alert.technicianId());
        row.setType(alert.type());
        row.setTitle(Strings.truncate(alert.title(), 200));
        row.setBody(alert.body());
        row.setJobId(alert.jobId());
        row.setDocumentId(alert.documentId());
        row.setSentBy(alert.sentBy());
        TechnicianAlert saved = alerts.save(row);

        Runnable deliver = () -> push.alert(alert.technicianId(), saved.getTitle(), pushBody(alert), urlOf(alert));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deliver.run();
                }
            });
        } else {
            deliver.run();
        }
        realtime.alertRaised(alert.technicianId());
        return saved;
    }

    @Transactional(readOnly = true)
    public TechnicianAlertsResponse recent(UUID technicianId) {
        return new TechnicianAlertsResponse(
                alerts.countByTechnicianIdAndReadAtIsNull(technicianId),
                alerts.findByTechnicianIdOrderByCreatedAtDesc(technicianId, PageRequest.of(0, RECENT))
                        .stream().map(TechnicianAlertsResponse.Alert::of).toList());
    }

    /** Marks one of their alerts read; someone else's, or one already read, is left alone. */
    @Transactional
    public TechnicianAlertsResponse markRead(UUID technicianId, UUID alertId) {
        alerts.markRead(alertId, technicianId, Instant.now());
        return recent(technicianId);
    }

    @Transactional
    public TechnicianAlertsResponse markAllRead(UUID technicianId) {
        alerts.markAllRead(technicianId, Instant.now());
        return recent(technicianId);
    }

    /** Where tapping the phone's alert opens: the job, their documents, or the list of alerts. */
    static String urlOf(Alert alert) {
        if (alert.jobId() != null) {
            return "/jobs/" + alert.jobId();
        }
        return alert.documentId() != null ? "/jobs/documents" : "/jobs/alerts";
    }

    /** A phone alert has little room: the first 180 characters of the body. */
    private static String pushBody(Alert alert) {
        return alert.body() == null ? "" : Strings.truncate(alert.body(), 180);
    }
}
