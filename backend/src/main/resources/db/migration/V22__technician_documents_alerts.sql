-- #92: a technician's own documents (renewed IDs, trade and OEM certifications), each with an
-- optional expiry date. Documents from their application stay where they are; a renewal of one
-- points back at it. The file lives in the documents bucket; this row holds only its metadata.
CREATE TABLE technician_documents (
    id                               UUID PRIMARY KEY      DEFAULT gen_random_uuid(),
    technician_id                    UUID         NOT NULL REFERENCES users (id),
    kind                             VARCHAR(32)  NOT NULL,
    title                            VARCHAR(255) NOT NULL,
    manufacturer                     VARCHAR(255),
    expires_on                       DATE,
    original_filename                VARCHAR(255) NOT NULL,
    content_type                     VARCHAR(100) NOT NULL,
    size_bytes                       BIGINT       NOT NULL,
    sha256                           VARCHAR(64)  NOT NULL,
    storage_key                      VARCHAR(255) NOT NULL UNIQUE,
    replaces_document_id             UUID REFERENCES technician_documents (id),
    replaces_application_document_id UUID REFERENCES application_documents (id),
    replaced_at                      TIMESTAMPTZ,
    reminded_30_at                   TIMESTAMPTZ,
    reminded_7_at                    TIMESTAMPTZ,
    created_at                       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT technician_documents_kind_check CHECK (kind IN (
        'ID_DOCUMENT', 'MATRIC_CERTIFICATE', 'PROOF_OF_RESIDENCE', 'CERTIFICATE', 'QUALIFICATION'))
);

CREATE INDEX technician_documents_technician_idx ON technician_documents (technician_id);
CREATE INDEX technician_documents_expiry_idx ON technician_documents (expires_on)
    WHERE replaced_at IS NULL AND expires_on IS NOT NULL;

-- #93: a controller can take a job off its technician, to send it to someone else or back to the
-- queue. The job ends CANCELLED and its dispatch WITHDRAWN, so the incident can go out again.
ALTER TABLE jobs DROP CONSTRAINT jobs_status_check;
ALTER TABLE jobs ADD CONSTRAINT jobs_status_check CHECK (status IN (
    'EN_ROUTE', 'ON_SITE', 'WORK_STARTED', 'ON_HOLD',
    'WORK_RESUMED', 'COMPLETE', 'SUBMITTED', 'CLOSED', 'CANCELLED'
));
ALTER TABLE jobs
    ADD COLUMN cancelled_at TIMESTAMPTZ,
    ADD COLUMN cancelled_by UUID REFERENCES users (id);

ALTER TABLE dispatches DROP CONSTRAINT dispatches_status_check;
ALTER TABLE dispatches ADD CONSTRAINT dispatches_status_check
    CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'WITHDRAWN'));

ALTER TABLE incident_events DROP CONSTRAINT incident_events_type_check;
ALTER TABLE incident_events ADD CONSTRAINT incident_events_type_check CHECK (event_type IN (
    'INCIDENT_LOGGED', 'INCIDENT_RECEIVED', 'DISPATCH_SENT', 'DISPATCH_RESENT',
    'DISPATCH_ACCEPTED', 'DISPATCH_DECLINED', 'DISPATCH_EXPIRED', 'INCIDENT_CLOSED',
    'RETURN_VISIT_REQUESTED', 'JOB_WITHDRAWN', 'TECHNICIAN_NOTE_SENT'
));

-- #93 (and #92's reminders): what a technician has been told, for the in-app list and its
-- unread count. Push goes to their registered devices as well; this is the record of it.
CREATE TABLE technician_alerts (
    id            UUID PRIMARY KEY      DEFAULT gen_random_uuid(),
    technician_id UUID         NOT NULL REFERENCES users (id),
    type          VARCHAR(24)  NOT NULL,
    title         VARCHAR(200) NOT NULL,
    body          TEXT,
    job_id        UUID REFERENCES jobs (id),
    document_id   UUID REFERENCES technician_documents (id),
    sent_by       UUID REFERENCES users (id),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    read_at       TIMESTAMPTZ,
    CONSTRAINT technician_alerts_type_check CHECK (type IN (
        'JOB_CANCELLED', 'JOB_REASSIGNED', 'JOB_CHANGED', 'CONTROLLER_NOTE', 'DOCUMENT_EXPIRING'))
);

CREATE INDEX technician_alerts_technician_idx ON technician_alerts (technician_id, created_at DESC);
