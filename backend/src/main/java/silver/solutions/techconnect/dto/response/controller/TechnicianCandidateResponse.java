package silver.solutions.techconnect.dto.response.controller;

import java.util.UUID;

/**
 * One technician in the controller's dispatch list. {@code score} is the total of
 * {@code scoreBreakdown}; see {@code TechnicianScore} for how each part is worked out.
 * {@code acceptRatePercent} is null until the technician has enough settled offers to judge.
 */
public record TechnicianCandidateResponse(
        UUID id,
        String name,
        int score,
        ScoreBreakdown scoreBreakdown,
        Double distanceKm,
        Double latitude,
        Double longitude,
        int matchedSkills,
        int totalRequiredSkills,
        long completedJobCount,
        Double acceptRatePercent,
        String status) {

    public record ScoreBreakdown(int skills, int availability, int trackRecord, int distance) {
    }
}
