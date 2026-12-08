package silver.solutions.techconnect.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A document a technician uploaded themselves (#92): a renewed ID, a new trade or OEM
 * certification. Like {@link ApplicationDocument}, the file lives in private storage under
 * {@link #storageKey}, {@link #contentType} is what its bytes were detected as, and
 * {@link #originalFilename} is sanitised display text only.
 *
 * <p>A renewal points at what it replaces, either an earlier upload or a document from their
 * application; the replaced upload gets {@link #replacedAt}, so only current documents are
 * reminded about and listed as current.
 */
@Entity
@Table(name = "technician_documents")
@Getter
@Setter
@NoArgsConstructor
public class TechnicianDocument {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "technician_id", nullable = false, updatable = false)
    private UUID technicianId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DocumentKind kind;

    @Column(nullable = false)
    private String title;

    /** Who issued an OEM certification (Hikvision, Cisco, ...); null for anything else. */
    private String manufacturer;

    /** The last day it is valid; null when it does not expire. */
    @Column(name = "expires_on")
    private LocalDate expiresOn;

    @Column(name = "original_filename", nullable = false)
    private String originalFilename;

    @Column(name = "content_type", nullable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(nullable = false)
    private String sha256;

    @Column(name = "storage_key", nullable = false, updatable = false)
    private String storageKey;

    @Column(name = "replaces_document_id")
    private UUID replacesDocumentId;

    @Column(name = "replaces_application_document_id")
    private UUID replacesApplicationDocumentId;

    @Column(name = "replaced_at")
    private Instant replacedAt;

    @Column(name = "reminded_30_at")
    private Instant reminded30At;

    @Column(name = "reminded_7_at")
    private Instant reminded7At;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
