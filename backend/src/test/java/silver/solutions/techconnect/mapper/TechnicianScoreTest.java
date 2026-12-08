package silver.solutions.techconnect.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import silver.solutions.techconnect.entity.TechnicianStatus;

class TechnicianScoreTest {

    private static TechnicianScore.Breakdown score(
            int matched, int required, TechnicianStatus status, Double km, long settled, long accepted, long closed) {
        return TechnicianScore.of(matched, required, status, km, settled, accepted, closed);
    }

    @Test
    void aPerfectCandidateScoresOneHundred() {
        TechnicianScore.Breakdown best = score(2, 2, TechnicianStatus.AVAILABLE, 0.0, 10, 10, 5);
        assertThat(best).isEqualTo(new TechnicianScore.Breakdown(40, 35, 15, 10));
        assertThat(best.total()).isEqualTo(100);
    }

    @Test
    void skillsScoreByTheShareMatched_andFullyWhenNoneAreRequired() {
        assertThat(score(1, 2, TechnicianStatus.OFFLINE, null, 0, 0, 0).skills()).isEqualTo(20);
        assertThat(score(0, 3, TechnicianStatus.OFFLINE, null, 0, 0, 0).skills()).isZero();
        assertThat(score(0, 0, TechnicianStatus.OFFLINE, null, 0, 0, 0).skills()).isEqualTo(40);
    }

    @Test
    void availabilityRanksAvailableThenOnAJobThenOffline() {
        assertThat(score(0, 0, TechnicianStatus.AVAILABLE, null, 0, 0, 0).availability()).isEqualTo(35);
        assertThat(score(0, 0, TechnicianStatus.ON_JOB, null, 0, 0, 0).availability()).isEqualTo(5);
        assertThat(score(0, 0, TechnicianStatus.OFFLINE, null, 0, 0, 0).availability()).isZero();
        assertThat(score(0, 0, null, null, 0, 0, 0).availability()).isZero();
    }

    @Test
    void trackRecordWeighsAcceptanceAndExperience() {
        // 3 of 4 accepted = 7.5, plus 2 closed jobs = 9.5, rounds to 10.
        assertThat(score(0, 0, TechnicianStatus.OFFLINE, null, 4, 3, 2).trackRecord()).isEqualTo(10);
        // Declines everything: no acceptance points, experience still counts.
        assertThat(score(0, 0, TechnicianStatus.OFFLINE, null, 6, 0, 3).trackRecord()).isEqualTo(3);
        // Experience stops counting at 5 closed jobs.
        assertThat(score(0, 0, TechnicianStatus.OFFLINE, null, 5, 5, 40).trackRecord()).isEqualTo(15);
    }

    @Test
    void aNewcomerGetsNeutralAcceptance_notZeroAndNotFull() {
        assertThat(score(0, 0, TechnicianStatus.OFFLINE, null, 0, 0, 0).trackRecord()).isEqualTo(5);
        // Two declines isn't enough to judge them on.
        assertThat(score(0, 0, TechnicianStatus.OFFLINE, null, 2, 0, 0).trackRecord()).isEqualTo(5);
    }

    @Test
    void distanceHalvesEveryTwentyFiveKm_neverReachesZero_andUnknownScoresNothing() {
        assertThat(score(0, 0, TechnicianStatus.OFFLINE, 0.0, 0, 0, 0).distance()).isEqualTo(10);
        assertThat(score(0, 0, TechnicianStatus.OFFLINE, 25.0, 0, 0, 0).distance()).isEqualTo(5);
        assertThat(score(0, 0, TechnicianStatus.OFFLINE, 100.0, 0, 0, 0).distance()).isEqualTo(2);
        assertThat(score(0, 0, TechnicianStatus.OFFLINE, 300.0, 0, 0, 0).distance()).isEqualTo(1);
        // Unknown must not beat known-but-far.
        assertThat(score(0, 0, TechnicianStatus.OFFLINE, null, 0, 0, 0).distance())
                .isLessThan(score(0, 0, TechnicianStatus.OFFLINE, 300.0, 0, 0, 0).distance());
    }

    @Test
    void withTheSameSkills_anAvailableTechnicianAlwaysOutranksOneWhoIsNot() {
        TechnicianScore.Breakdown availableWorstCase = score(1, 2, TechnicianStatus.AVAILABLE, null, 10, 0, 0);
        TechnicianScore.Breakdown onJobBestCase = score(1, 2, TechnicianStatus.ON_JOB, 0.0, 10, 10, 50);
        assertThat(availableWorstCase.total()).isGreaterThan(onJobBestCase.total());
    }

    @Test
    void withOneSkillRequired_havingItOutranksAnyTrackRecordOrDistance() {
        TechnicianScore.Breakdown skilledWorstCase = score(1, 1, TechnicianStatus.AVAILABLE, null, 10, 0, 0);
        TechnicianScore.Breakdown unskilledBestCase = score(0, 1, TechnicianStatus.AVAILABLE, 0.0, 10, 10, 50);
        assertThat(skilledWorstCase.total()).isGreaterThan(unskilledBestCase.total());
    }
}
