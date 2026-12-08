package silver.solutions.techconnect.entity;

/** Why a visit could not finish the work and someone has to go back (#90). */
public enum ReturnVisitReason {
    /** A part is on order. */
    PARTS,
    /** The technician couldn't get in, or the client wasn't available. */
    ACCESS,
    /** It needs someone with other skills or equipment. */
    SPECIALIST,
    OTHER;

    /** As the controller and the Freshdesk note say it. */
    public String label() {
        return switch (this) {
            case PARTS -> "Waiting for parts";
            case ACCESS -> "No access to site";
            case SPECIALIST -> "Needs a specialist";
            case OTHER -> "Other";
        };
    }
}
