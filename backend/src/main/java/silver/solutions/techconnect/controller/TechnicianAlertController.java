package silver.solutions.techconnect.controller;

import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import silver.solutions.techconnect.dto.response.technician.TechnicianAlertsResponse;
import silver.solutions.techconnect.security.AuthenticatedUser;
import silver.solutions.techconnect.service.TechnicianAlertService;

/** The signed-in technician's alerts (#93): the recent ones, and marking them read. */
@RestController
@RequestMapping("/v1/technician/alerts")
public class TechnicianAlertController {

    private final TechnicianAlertService alerts;

    public TechnicianAlertController(TechnicianAlertService alerts) {
        this.alerts = alerts;
    }

    @GetMapping
    public TechnicianAlertsResponse recent(@AuthenticationPrincipal AuthenticatedUser principal) {
        return alerts.recent(principal.id());
    }

    @PostMapping("/{id}/read")
    public TechnicianAlertsResponse markRead(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID id) {
        return alerts.markRead(principal.id(), id);
    }

    @PostMapping("/read")
    public TechnicianAlertsResponse markAllRead(@AuthenticationPrincipal AuthenticatedUser principal) {
        return alerts.markAllRead(principal.id());
    }
}
