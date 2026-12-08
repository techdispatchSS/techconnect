package silver.solutions.techconnect.controller;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import silver.solutions.techconnect.dto.response.common.ExpiringDocumentResponse;
import silver.solutions.techconnect.service.TechnicianDocumentService;

/**
 * Technicians' documents that have expired or are about to (#92). The controller sees them where
 * they choose who to send; the manager where they look after the people. Same list for both.
 */
@RestController
public class ExpiringDocumentsController {

    private final TechnicianDocumentService documents;

    public ExpiringDocumentsController(TechnicianDocumentService documents) {
        this.documents = documents;
    }

    @GetMapping("/v1/controller/technician-documents/expiring")
    public List<ExpiringDocumentResponse> forController() {
        return documents.expiring();
    }

    @GetMapping("/v1/admin/technician-documents/expiring")
    public List<ExpiringDocumentResponse> forManager() {
        return documents.expiring();
    }
}
