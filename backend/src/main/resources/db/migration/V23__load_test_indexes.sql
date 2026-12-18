-- The queries that took the most database time in the December 2026 load test, on a year of jobs.

-- Reports and "My week": the jobs taken on between two dates.
CREATE INDEX jobs_created_at_idx ON jobs (created_at);

-- Earlier visits to the same address, looked up each time a job is opened. Written as the query is.
CREATE INDEX incidents_site_address_idx ON incidents (lower(trim(BOTH FROM site_address)));

-- The incident queue's order, so a page no longer sorts every incident ever logged.
CREATE INDEX incidents_queue_order_idx ON incidents (sla_due_at, created_at DESC);
