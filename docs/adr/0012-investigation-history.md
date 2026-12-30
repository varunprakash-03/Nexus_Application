# 0012 · Keep incident history separate from live state

A detector restart clears the in-memory event list. A lab also has a different detector from the one serving the developer. Preserve GET /incidents as a direct read of active development events. Use an independent PostgreSQL 17 container, volume, database and investigation_history schema for the archive. The investigator account owns only its schema. Database credentials stay in ignored files. Keep the API on loopback because it has no user authorization.

## Collection

At startup and every ten seconds, collect detector events and completed lab result files. Polling is best effort. Events can be missed if the detector forgets them before collection. Never infer recovery from a disappearing event. Keep a known resolution if a delayed observation arrives. Missing resolution in the archive does not prove a current outage.

The lab folder UUID must match the file's project. Import completed events and match the investigation's original event identity before committing. A detector-loss exercise has no application incident. Each lab investigation has a stable ID derived from its project and incident. Repeated imports preserve the first snapshot. Invalid files are skipped. Imported input is local and unauthenticated. Treat it as evidence for a demonstration only.

Live POST results have separate investigation IDs. Store the normalized probe states and two correlation flags, then render the current rule assessment on read. Preserve provider results separately with live, replay or operator provenance. A provider command saves its receipt beside the original result for later ingestion. A pasted result can be recorded as operator evidence. The saved timestamp records archival time. No archive request reruns inference.

## Limits and extension

Nexus target names, Prometheus queries, log markers, tracing service names and diagnostic rules are application-specific. Supporting a second application requires a registered service identity, authorized data sources, mappings for these signals, and isolation of each application's history and queries. Do not expose this local demonstration as a shared monitoring service.

## Interview practice

- Why does the archive preserve unresolved events when the detector disappears?
- How could a durable event stream address gaps between polls?
- How would two applications using the same probe names stay isolated?
