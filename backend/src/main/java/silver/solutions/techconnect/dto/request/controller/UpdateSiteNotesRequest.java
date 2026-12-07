package silver.solutions.techconnect.dto.request.controller;

import jakarta.validation.constraints.Size;

/**
 * The notes a controller keeps on an incident for whoever goes to site (#87). Each replaces what
 * was there; blank clears it.
 */
public record UpdateSiteNotesRequest(
        @Size(max = 4000) String accessNotes,
        @Size(max = 128) String infrastructureType,
        @Size(max = 4000) String inventoryNotes) {
}
