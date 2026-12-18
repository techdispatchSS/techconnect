package silver.solutions.techconnect.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import silver.solutions.techconnect.dto.response.controller.ReportResponse;
import silver.solutions.techconnect.dto.response.technician.MyWeekResponse;
import silver.solutions.techconnect.dto.response.technician.MyWeekResponse.Period;
import silver.solutions.techconnect.dto.response.technician.MyWeekResponse.PeriodKey;
import silver.solutions.techconnect.entity.DispatchResponseStatus;
import silver.solutions.techconnect.entity.JobStatus;
import silver.solutions.techconnect.mapper.TechnicianScore;
import silver.solutions.techconnect.repository.DispatchResponseRepository;
import silver.solutions.techconnect.repository.JobRepository;

/**
 * The technician's "My week" (#91). Each period's figures come from the controller's report for
 * the same technician and dates, so what the technician sees is what the controller sees. Weeks
 * run Monday to Sunday in the phone's time zone.
 */
@Service
public class TechnicianWeekService {

    private final ReportService reports;
    private final DispatchResponseRepository responses;
    private final JobRepository jobs;

    public TechnicianWeekService(
            ReportService reports, DispatchResponseRepository responses, JobRepository jobs) {
        this.reports = reports;
        this.responses = responses;
        this.jobs = jobs;
    }

    /** One snapshot for every period, as in the report itself. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MyWeekResponse forTechnician(UUID technicianId, String zoneId) {
        ReportService.Range today = ReportService.range(null, null, zoneId);
        LocalDate now = today.to();
        LocalDate monday = now.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        List<Period> periods = List.of(
                period(technicianId, PeriodKey.THIS_WEEK, monday, now, zoneId),
                period(technicianId, PeriodKey.LAST_WEEK, monday.minusWeeks(1), monday.minusDays(1), zoneId),
                period(technicianId, PeriodKey.THIS_MONTH, now.withDayOfMonth(1), now, zoneId));
        return new MyWeekResponse(today.zone().getId(), periods, trackRecord(technicianId));
    }

    private Period period(UUID technicianId, PeriodKey key, LocalDate from, LocalDate to, String zoneId) {
        ReportResponse.TechnicianRow row = reports.technicianRow(technicianId, ReportService.range(from, to, zoneId));
        return new Period(key, from, to, row.invited(), row.accepted(), row.jobs(), row.jobsClosed(),
                row.onSiteHours(), row.travelHours(), row.distanceKm());
    }

    /** The same figures the dispatch list scores them on (see {@link TechnicianScore}). */
    private MyWeekResponse.TrackRecord trackRecord(UUID technicianId) {
        Instant since = Instant.now().minus(Duration.ofDays(TechnicianScore.TRACK_RECORD_DAYS));
        long settled = 0;
        long accepted = 0;
        for (Object[] row : responses.countSettledSince(List.of(technicianId), since, DispatchResponseStatus.PENDING)) {
            long n = (Long) row[2];
            settled += n;
            if (row[1] == DispatchResponseStatus.ACCEPTED) {
                accepted += n;
            }
        }
        long closed = jobs.countByTechnicianIdAndStatus(technicianId, JobStatus.CLOSED);
        Double percent = settled < TechnicianScore.MIN_ANSWERED_OFFERS
                ? null
                : BigDecimal.valueOf(accepted * 100.0 / settled).setScale(1, RoundingMode.HALF_UP).doubleValue();
        return new MyWeekResponse.TrackRecord(
                TechnicianScore.TRACK_RECORD_DAYS,
                settled,
                accepted,
                percent,
                TechnicianScore.MIN_ANSWERED_OFFERS,
                closed,
                TechnicianScore.trackRecord(settled, accepted, closed),
                TechnicianScore.ACCEPTANCE_MAX + TechnicianScore.EXPERIENCE_MAX);
    }
}
