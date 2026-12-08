-- #89: a part's catalogue number, next to its name and serial, for billing.
ALTER TABLE parts_used ADD COLUMN part_number VARCHAR(128);

-- #89: a photo of a replaced part's serial plate sits with the job's other photos.
ALTER TABLE job_photos DROP CONSTRAINT IF EXISTS job_photos_phase_check;
ALTER TABLE job_photos ALTER COLUMN phase TYPE VARCHAR(16);
ALTER TABLE job_photos ADD CONSTRAINT job_photos_phase_check
    CHECK (phase IN ('BEFORE', 'AFTER', 'PART'));

-- #90: a visit that could not finish the work, and why. The job is reported and closed as usual;
-- its incident stays open for the return visit.
ALTER TABLE jobs
    ADD COLUMN return_visit_reason VARCHAR(16)
        CHECK (return_visit_reason IN ('PARTS', 'ACCESS', 'SPECIALIST', 'OTHER')),
    ADD COLUMN return_visit_notes  TEXT;

-- The incident carries the request until a follow-up is dispatched, so the queue can flag it
-- without looking through jobs.
ALTER TABLE incidents
    ADD COLUMN return_visit_job_id       UUID REFERENCES jobs (id),
    ADD COLUMN return_visit_reason       VARCHAR(16),
    ADD COLUMN return_visit_notes        TEXT,
    ADD COLUMN return_visit_requested_at TIMESTAMPTZ;

ALTER TABLE incident_events DROP CONSTRAINT incident_events_type_check;
ALTER TABLE incident_events ADD CONSTRAINT incident_events_type_check CHECK (event_type IN (
    'INCIDENT_LOGGED', 'INCIDENT_RECEIVED', 'DISPATCH_SENT', 'DISPATCH_RESENT',
    'DISPATCH_ACCEPTED', 'DISPATCH_DECLINED', 'DISPATCH_EXPIRED', 'INCIDENT_CLOSED',
    'RETURN_VISIT_REQUESTED'
));
