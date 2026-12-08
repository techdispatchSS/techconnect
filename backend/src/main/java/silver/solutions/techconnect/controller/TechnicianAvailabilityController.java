package silver.solutions.techconnect.controller;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import silver.solutions.techconnect.dto.request.technician.ReportLocationRequest;
import silver.solutions.techconnect.dto.request.technician.UpdateAvailabilityRequest;
import silver.solutions.techconnect.dto.response.technician.MyWeekResponse;
import silver.solutions.techconnect.dto.response.technician.TechnicianAvailabilityResponse;
import silver.solutions.techconnect.security.AuthenticatedUser;
import silver.solutions.techconnect.service.TechnicianAvailabilityService;
import silver.solutions.techconnect.service.TechnicianWeekService;

/**
 * A technician's own availability and location (FR-05, T-14). TECHNICIAN-only — enforced
 * centrally by the {@code /v1/technician/**} rule in {@code SecurityConfig}. Always about the
 * authenticated caller, so nobody can put someone else on or off duty.
 */
@RestController
@RequestMapping("/v1/technician")
public class TechnicianAvailabilityController {

    private final TechnicianAvailabilityService availability;
    private final TechnicianWeekService week;

    public TechnicianAvailabilityController(
            TechnicianAvailabilityService availability, TechnicianWeekService week) {
        this.availability = availability;
        this.week = week;
    }

    /**
     * "My week" (#91): this week, last week and this month, and their track record. {@code zone}
     * is the phone's time zone, which decides where a week starts and ends.
     */
    @GetMapping("/week")
    public MyWeekResponse myWeek(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(required = false) String zone) {
        return week.forTechnician(principal.id(), zone);
    }

    @GetMapping("/availability")
    public TechnicianAvailabilityResponse get(@AuthenticationPrincipal AuthenticatedUser principal) {
        return availability.current(principal.id());
    }

    /** On or off duty. 409 while they hold a job that is not complete yet. */
    @PutMapping("/availability")
    public TechnicianAvailabilityResponse update(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody UpdateAvailabilityRequest request) {
        return availability.setAvailable(principal.id(), request.available());
    }

    @PutMapping("/location")
    public TechnicianAvailabilityResponse reportLocation(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody ReportLocationRequest request) {
        return availability.reportLocation(principal.id(), request.latitude(), request.longitude());
    }
}
