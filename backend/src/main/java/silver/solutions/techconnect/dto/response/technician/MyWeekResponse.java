package silver.solutions.techconnect.dto.response.technician;

import java.time.LocalDate;
import java.util.List;

/**
 * A technician's own figures (#91): what they did this week, last week and this month, counted as
 * the controller's report counts them, and the track record their dispatch score is built from.
 */
public record MyWeekResponse(String zone, List<Period> periods, TrackRecord trackRecord) {

    public enum PeriodKey { THIS_WEEK, LAST_WEEK, THIS_MONTH }

    /**
     * Jobs taken on in the period (by when they were accepted), how many have been closed, and
     * the totals over them. Hours and distance are null when no job had the figure.
     */
    public record Period(
            PeriodKey key,
            LocalDate from,
            LocalDate to,
            long offers,
            long accepted,
            long jobs,
            long jobsClosed,
            Double onSiteHours,
            Double travelHours,
            Double distanceKm) {
    }

    /**
     * Over the last {@code days} days: offers settled (accepted, declined or let lapse) and how
     * many were accepted; and jobs closed, ever. {@code points} is the track-record part of the
     * dispatch score, out of {@code maxPoints}. {@code acceptancePercent} is null until there are
     * enough settled offers to judge, when acceptance counts as neutral.
     */
    public record TrackRecord(
            int days,
            long offersSettled,
            long offersAccepted,
            Double acceptancePercent,
            int minOffersToJudge,
            long jobsClosed,
            int points,
            int maxPoints) {
    }
}
