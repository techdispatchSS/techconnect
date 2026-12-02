package silver.solutions.techconnect.entity;

/** How a job's travel distance was worked out. */
public enum DistanceSource {
    /** A driving route from the routing service. */
    ROAD,
    /** As the crow flies: no routing service configured, or it could not be reached. */
    STRAIGHT_LINE
}
