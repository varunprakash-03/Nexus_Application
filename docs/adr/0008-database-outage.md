# 0008 · A repeatable database outage exercise

Run one disposable Compose project for each experiment. The launcher checks for a local Windows Docker context. The runner generates a UUID project name, temporary account and storage secrets, and resolves loopback ports from that project. Only packaged JARs and monitoring configuration are mounted read-only. The detector's default loopback probes are overridden inside the lab using PROBE_NEXUS and PROBE_BACKUP. There is no public failure injection endpoint.

## Hypothesis

When the primary database is unavailable, an authenticated employee can still download the last verified shared file from the separate continuity store, and private files remain absent. Only the Nexus target should open an incident.

## Evidence

1. Start with both targets healthy, upload private and shared fixtures and check the complete snapshot. Verify the shared bytes before injection.
2. Stop only the lab primary PostgreSQL service. Require HTTP 503 from Nexus health and the primary download. Wait for the same monitoring stack to report an incident and for the worker to mark the saved catalog SOURCE_UNAVAILABLE.
3. Verify exact bytes through the authenticated backup API. Request the private document by ID and expect 404. Check the lab Grafana status and incident timeline with Chrome.
4. Restart the same database container. Check that its original document remains downloadable, synchronization returns to SYNCED, both probes return to HEALTHY, and exactly one incident exists with the original ID and a resolution timestamp.

## Measurement limits

Detection and recovery use a monotonic client clock from the start of each Docker command until the runner observes the expected detector API state. They include command and polling delay. The detector also reports its own observation timestamps. Download time covers one small HTTP request with a preconfigured client. The lab polls synchronization every two seconds, scrapes every two seconds and sets a one-second primary connection pool timeout. The live stack uses different timings.

A controlled PostgreSQL stop differs from a crash or corrupt disk. The runner initiates the restart. The detector observes recovery automatically. The lab shares one Docker engine. Its results cannot establish infrastructure-level availability or a production latency guarantee.

## Interview practice

- Why verify both the backup file and the primary download during a failure?
- Why can the status card and incident timeline change at different times?
- What would an object store outage reveal that a database stop cannot?
