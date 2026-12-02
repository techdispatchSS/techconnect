-- Customer sign-off on the job card, before/after photos, and travel and on-site figures.

-- The customer's sign-off, captured on the technician's phone when the report is submitted.
-- Either a name and a finger signature, or the reason no customer could sign. The date is the
-- server's, at submission.
ALTER TABLE jobs
    ADD COLUMN signoff_customer_name    VARCHAR(200),
    ADD COLUMN signoff_signature_key    VARCHAR(255),
    ADD COLUMN signoff_signed_at        TIMESTAMPTZ,
    ADD COLUMN signoff_waived_reason    VARCHAR(500);

-- Where the technician set off from (their last reported position at accept, if recent) and
-- where they were when they said they had arrived. Both optional: a phone may refuse location.
ALTER TABLE jobs
    ADD COLUMN start_latitude           NUMERIC(9, 6),
    ADD COLUMN start_longitude          NUMERIC(9, 6),
    ADD COLUMN arrival_latitude         NUMERIC(9, 6),
    ADD COLUMN arrival_longitude        NUMERIC(9, 6),
    -- ROAD: a driving route from a routing service; STRAIGHT_LINE: as the crow flies.
    ADD COLUMN travel_distance_km       NUMERIC(8, 1),
    ADD COLUMN travel_distance_source   VARCHAR(16)
        CHECK (travel_distance_source IN ('ROAD', 'STRAIGHT_LINE')),
    -- The routing service's driving-time estimate for that route; null for a straight line.
    ADD COLUMN route_drive_minutes      INTEGER,
    -- Measured from the recorded status changes, not entered by hand.
    ADD COLUMN travel_minutes           INTEGER,
    ADD COLUMN on_hold_minutes          INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN on_site_minutes          INTEGER;

-- Photos the technician takes on site: before the work and after it.
CREATE TABLE job_photos (
    id                UUID PRIMARY KEY     DEFAULT gen_random_uuid(),
    job_id            UUID        NOT NULL REFERENCES jobs (id),
    phase             VARCHAR(8)  NOT NULL CHECK (phase IN ('BEFORE', 'AFTER')),
    -- What the job was doing when the photo arrived, so a "before" photo sent after the work
    -- was complete can be shown as such.
    job_status        VARCHAR(32) NOT NULL,
    content_type      VARCHAR(64) NOT NULL,
    size_bytes        BIGINT      NOT NULL,
    sha256            VARCHAR(64) NOT NULL,
    storage_key       VARCHAR(255) NOT NULL UNIQUE,
    uploaded_by       UUID        NOT NULL REFERENCES users (id),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX job_photos_job_idx ON job_photos (job_id);
