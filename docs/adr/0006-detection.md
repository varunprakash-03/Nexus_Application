# 0006 · Observe two independent local endpoints

The monitor runs in its own Java process so it can record failure when Nexus stops. Two scheduled tasks have separate workers and wait five seconds after each probe finishes. Connect timeout is one second and the request timeout is two seconds. The delay includes probe duration, so three probes do not imply a fixed detection time.

Nexus must report UP from its health endpoint. The backup target checks for a password field on its login page. A failed connection, timeout, 5xx or explicit DOWN or OUT_OF_SERVICE counts as failure. Malformed output, redirects and 404 are invalid observations. These interrupt consecutive counts and cannot resolve an open incident.

1. Start UNKNOWN. A successful check gives HEALTHY.
2. The first two consecutive failures give DEGRADED. The third opens a single incident and sets UNAVAILABLE. Record the first failure time separately from detection.
3. One or two successes during an incident give RECOVERING. A relapse keeps the same incident ID. Three consecutive successes resolve it.

Only fixed targets and bounded signal names become metric labels. Incident IDs go into structured logs. Each target retains at most one active incident. Resolved history is limited to the latest 100 across both targets. No credentials, response bodies, root cause guesses or remediation actions are included in incident events.

Three checks are an initial trade-off between transient noise and detection time. Measure these thresholds under controlled outages before tuning them. In-memory state cannot bridge a detector restart. The host remains a shared failure domain.

## Interview questions

- Why does the monitor distinguish unknown probe results from confirmed outages?
- How can you distinguish a quiet system from a failed detector?
