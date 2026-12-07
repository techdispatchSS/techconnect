-- Technician job essentials (#86-#88).

-- How to get in on site (gate codes, who has the keys, where to park), kept by the controller next
-- to the existing infrastructure and inventory notes, and shown to the technician holding the job.
ALTER TABLE incidents ADD COLUMN access_notes TEXT;

-- Requests the technician app made while offline and sent later (#88). The app gives each action a
-- key; one seen before is not done again, so a retry after a dropped connection is harmless.
CREATE TABLE technician_requests (
    idempotency_key VARCHAR(64)  NOT NULL,
    technician_id   UUID         NOT NULL REFERENCES users (id),
    job_id          UUID         NOT NULL REFERENCES jobs (id),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (technician_id, idempotency_key)
);

CREATE INDEX technician_requests_created_idx ON technician_requests (created_at);
