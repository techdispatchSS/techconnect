package silver.solutions.techconnect.mapper;

import silver.solutions.techconnect.entity.TechnicianStatus;

/**
 * How well a technician suits an incident, out of 100: the order the controller's dispatch list
 * is shown in.
 *
 * <ul>
 *   <li><b>Skills, up to 40:</b> the share of the incident's required skills the technician has.
 *       With no skills required, everyone gets all 40, and the other parts decide.
 *   <li><b>Availability, up to 35:</b> 35 when Available, 5 when on a job (working and reachable,
 *       but busy), 0 when offline.
 *   <li><b>Track record, up to 15:</b> up to 10 for the share of offers accepted over the last
 *       {@value #TRACK_RECORD_DAYS} days, and up to 5 for experience (1 a closed job, 5 at most). A
 *       technician with fewer than {@value #MIN_ANSWERED_OFFERS} settled offers gets a neutral 5 for
 *       acceptance, so a newcomer is neither buried nor promoted.
 *   <li><b>Distance, up to 10:</b> {@code 10 / (1 + km / 25)}: 10 on site, 5 at 25 km, 2 at 100 km.
 *       It falls fastest nearby, where a few km matter most, and never reaches 0, so far-away
 *       technicians still rank by distance. An unknown position scores 0: no known position must not
 *       outrank one that is known to be far.
 * </ul>
 *
 * <p>What the weights guarantee: being Available (35) is worth more than being on a job (5) plus the
 * most track record and distance can add (25), so between two technicians with the same skill
 * match, an Available one always ranks above one who isn't.
 *
 * <p>What they don't: missing a required skill costs 40 divided by the number required. With one
 * skill required that outweighs track record and distance together, so between two technicians
 * with the same availability, the one with the skill ranks first. With two or more, a technician
 * missing one can outrank a fully-skilled one who is far away or has a poor record. That is
 * deliberate: the list ranks, and the controller still chooses who to send the offer to.
 */
public final class TechnicianScore {

    public static final int SKILLS_MAX = 40;
    public static final int AVAILABLE = 35;
    public static final int ON_JOB = 5;
    public static final int ACCEPTANCE_MAX = 10;
    public static final int EXPERIENCE_MAX = 5;
    public static final int DISTANCE_MAX = 10;

    /** How far back acceptance is judged. */
    public static final int TRACK_RECORD_DAYS = 90;
    /** Fewer settled offers than this, and acceptance isn't judged yet. */
    public static final int MIN_ANSWERED_OFFERS = 3;
    /** Distance at which the distance points halve. */
    private static final double HALF_POINTS_KM = 25.0;

    private TechnicianScore() {
    }

    /** The score's four parts, each rounded to a whole point, and their total. */
    public record Breakdown(int skills, int availability, int trackRecord, int distance) {

        public int total() {
            return skills + availability + trackRecord + distance;
        }
    }

    /**
     * @param offersSettled offers in the last {@value #TRACK_RECORD_DAYS} days this technician
     *     accepted, declined or let lapse (pending ones aren't settled yet)
     * @param offersAccepted of those, how many they accepted
     * @param closedJobs jobs of theirs that have been closed, ever
     */
    public static Breakdown of(
            int matchedSkills,
            int totalRequiredSkills,
            TechnicianStatus status,
            Double distanceKm,
            long offersSettled,
            long offersAccepted,
            long closedJobs) {

        double skillShare = totalRequiredSkills == 0 ? 1.0 : (double) matchedSkills / totalRequiredSkills;
        int skills = (int) Math.round(skillShare * SKILLS_MAX);

        int availability = switch (status == null ? TechnicianStatus.OFFLINE : status) {
            case AVAILABLE -> AVAILABLE;
            case ON_JOB -> ON_JOB;
            case OFFLINE -> 0;
        };

        int trackRecord = trackRecord(offersSettled, offersAccepted, closedJobs);

        int distance = distanceKm == null
                ? 0
                : (int) Math.round(DISTANCE_MAX / (1 + Math.max(0, distanceKm) / HALF_POINTS_KM));

        return new Breakdown(skills, availability, trackRecord, distance);
    }

    /** The track-record part on its own, out of {@code ACCEPTANCE_MAX + EXPERIENCE_MAX}. */
    public static int trackRecord(long offersSettled, long offersAccepted, long closedJobs) {
        double acceptance = offersSettled < MIN_ANSWERED_OFFERS
                ? ACCEPTANCE_MAX / 2.0
                : ACCEPTANCE_MAX * (double) offersAccepted / offersSettled;
        double experience = Math.min(closedJobs, EXPERIENCE_MAX);
        return (int) Math.round(acceptance + experience);
    }
}
