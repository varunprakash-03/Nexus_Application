CREATE TABLE IF NOT EXISTS applications (
    name text PRIMARY KEY,
    port integer CHECK (port BETWEEN 1024 AND 65535),
    path text,
    enabled boolean NOT NULL DEFAULT true,
    checked timestamptz,
    last_ok timestamptz,
    failed_since timestamptz,
    failures smallint NOT NULL DEFAULT 0,
    successes smallint NOT NULL DEFAULT 0,
    signal text,
    CHECK ((name='nexus' AND port IS NULL AND path IS NULL)
        OR (name<>'nexus' AND port IS NOT NULL AND path IS NOT NULL)),
    UNIQUE(port,path)
);
INSERT INTO applications(name) VALUES ('nexus') ON CONFLICT DO NOTHING;
CREATE TABLE IF NOT EXISTS incidents (
    id uuid PRIMARY KEY,
    origin text NOT NULL CHECK (origin IN ('lab','development')),
    project uuid,
    target text NOT NULL,
    first_failure timestamptz NOT NULL,
    detected timestamptz NOT NULL,
    resolved timestamptz,
    CHECK (first_failure <= detected AND (resolved IS NULL OR resolved >= detected))
);
ALTER TABLE incidents ADD COLUMN IF NOT EXISTS application text NOT NULL DEFAULT 'nexus'
    REFERENCES applications(name);
CREATE INDEX IF NOT EXISTS application_timeline ON incidents(application, detected DESC);
CREATE UNIQUE INDEX IF NOT EXISTS one_open_http_incident ON incidents(application)
    WHERE target='http-health' AND resolved IS NULL;
CREATE TABLE IF NOT EXISTS investigations (
    id uuid PRIMARY KEY,
    incident_id uuid NOT NULL REFERENCES incidents(id),
    saved_at timestamptz NOT NULL DEFAULT now(),
    evidence jsonb NOT NULL
);
CREATE INDEX IF NOT EXISTS incident_timeline ON incidents (detected DESC, id);
CREATE INDEX IF NOT EXISTS investigation_incidents ON investigations (incident_id);
CREATE TABLE IF NOT EXISTS reviews (
    id uuid PRIMARY KEY,
    investigation_id uuid NOT NULL REFERENCES investigations(id),
    provenance text NOT NULL CHECK (provenance IN ('operator','replay','live')),
    saved_at timestamptz NOT NULL DEFAULT now(),
    result jsonb NOT NULL
);
CREATE INDEX IF NOT EXISTS review_reports ON reviews (investigation_id);
