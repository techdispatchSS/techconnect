package silver.solutions.techconnect.mapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import silver.solutions.techconnect.dto.response.controller.DispatchCreateResponse;
import silver.solutions.techconnect.dto.response.controller.TechnicianCandidateResponse;
import silver.solutions.techconnect.entity.Dispatch;
import silver.solutions.techconnect.entity.TechnicianProfile;
import silver.solutions.techconnect.entity.TechnicianStatus;
import silver.solutions.techconnect.entity.User;

@Component
public class DispatchMapper {

    private static final double EARTH_RADIUS_KM = 6371.0;

    public DispatchCreateResponse toCreateResponse(Dispatch dispatch, List<UUID> invitedTechnicianIds) {
        return new DispatchCreateResponse(
                dispatch.getId(),
                dispatch.getIncidentId(),
                dispatch.getDispatchType(),
                dispatch.getStatus(),
                dispatch.getExpiresAt(),
                invitedTechnicianIds);
    }

    public TechnicianCandidateResponse toCandidateResponse(
            User technician,
            TechnicianProfile profile,
            BigDecimal incidentLat,
            BigDecimal incidentLng,
            int matchedSkills,
            int totalRequiredSkills,
            long completedJobCount,
            long offersSettled,
            long offersAccepted) {

        Double distanceKm = distanceBetween(
                profile == null ? null : profile.getLastLatitude(),
                profile == null ? null : profile.getLastLongitude(),
                incidentLat, incidentLng);

        TechnicianStatus status = profile == null ? TechnicianStatus.OFFLINE : profile.getStatus();
        TechnicianScore.Breakdown score = TechnicianScore.of(
                matchedSkills, totalRequiredSkills, status, distanceKm,
                offersSettled, offersAccepted, completedJobCount);
        Double acceptRate = offersSettled < TechnicianScore.MIN_ANSWERED_OFFERS
                ? null
                : Math.round(offersAccepted * 1000.0 / offersSettled) / 10.0;

        return new TechnicianCandidateResponse(
                technician.getId(),
                technician.getName(),
                score.total(),
                new TechnicianCandidateResponse.ScoreBreakdown(
                        score.skills(), score.availability(), score.trackRecord(), score.distance()),
                distanceKm,
                profile == null || profile.getLastLatitude() == null ? null : profile.getLastLatitude().doubleValue(),
                profile == null || profile.getLastLongitude() == null ? null : profile.getLastLongitude().doubleValue(),
                matchedSkills,
                totalRequiredSkills,
                completedJobCount,
                acceptRate,
                status.name());
    }

    /** Straight-line km to one decimal, or null when either end has no position. */
    public static Double distanceBetween(BigDecimal lat1, BigDecimal lng1, BigDecimal lat2, BigDecimal lng2) {
        if (lat1 == null || lng1 == null || lat2 == null || lng2 == null) {
            return null;
        }
        double dLat = Math.toRadians(lat2.doubleValue() - lat1.doubleValue());
        double dLng = Math.toRadians(lng2.doubleValue() - lng1.doubleValue());
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1.doubleValue())) * Math.cos(Math.toRadians(lat2.doubleValue()))
                        * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return Math.round(EARTH_RADIUS_KM * c * 10) / 10.0;
    }
}
