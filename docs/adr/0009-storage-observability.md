# 0009 · Distinguish bucket access from database health

## Decision

Keep Actuator health independent of object storage. The detector polls GET /api/health/storage through Nexus every five seconds. Nexus uses its existing S3 client to issue HeadBucket with a 1.2 second call budget inside the detector's two-second timeout. The anonymous response contains just UP (200) or DOWN (503). No file is read. A third scheduler thread lets the checks progress independently.

A failed probe means Nexus cannot confirm access. A missing bucket, permission change, timeout or Nexus outage can all trigger it. If Nexus itself disappears, both Nexus and storage probes can fail. A successful bucket check cannot establish the integrity or readability of any single file.

## Exercise

Use the disposable Windows Docker lab from [ADR 0008](0008-database-outage.md). Stop only its SeaweedFS container. Check that profile, metadata and Actuator remain available, that the bucket probe and primary download return 503, and that the detector opens exactly one object-storage incident. Compare the backup bytes and require 404 for the private fixture. Restart the same container, verify the original download and require the incident to resolve.

An unchanged snapshot can stay SYNCED because it reuses verified bytes while catalog access works. This experiment says nothing about fetching a newly published revision during a storage outage.

## Optional correlation

The [Java agent](https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/tag/v2.34.0) runs only in the three temporary Java containers. The launcher verifies the pinned SHA-256 before starting. OTLP over HTTP sends logs to [Loki](https://github.com/grafana/loki/releases/tag/v3.7.11) and spans to [Tempo](https://github.com/grafana/tempo/releases/tag/v3.1.2) on the lab network. Prometheus continues scraping metrics. No additional host ports are published.

The test injects a unique sampled W3C traceparent into the failing download. It uses the authenticated Grafana proxy to find the fixed warning in Loki with that trace ID, then fetches the same trace from Tempo and checks for HTTP 503. This tests the data path independently of Grafana's Explore UI. The trace ID is structured metadata, never a Prometheus label. The warning omits file names, keys, credentials and exception text. Use fictional data only because automatic instrumentation can record request paths and other contextual information.

## Interview practice

- Why can the database and backup both look healthy while downloads fail?
- Why is a trace ID a poor metric label?
- What other evidence would distinguish a bucket permission change from an unreachable server?
