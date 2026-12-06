package silver.solutions.techconnect.service;

/**
 * Private object storage for proof of work: technicians' before and after photos and customers'
 * signatures. Kept apart from applicants' documents because it is kept far longer (years, for
 * billing disputes) and read by different people. Like {@link DocumentStorage}, nothing hands out
 * a storage URL: every read goes through an authenticated endpoint. A separate type, not a
 * subtype, so the two stores can never be injected in each other's place.
 */
public interface JobEvidenceStorage {

    void put(String key, byte[] content, String contentType);

    byte[] get(String key);

    /** Best-effort: used to undo an upload when the rest of a submission fails. */
    void delete(String key);
}
