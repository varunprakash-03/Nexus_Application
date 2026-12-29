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
