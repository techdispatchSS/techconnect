package silver.solutions.techconnect.dto.request.controller;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A short note from the controller to the technician on a job (#93). */
public record TechnicianNoteRequest(@NotBlank @Size(max = 500) String message) {
}
