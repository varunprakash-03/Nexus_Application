# 0005 · Independent shared-document snapshot

The Phase 3 prototype has a separate Spring process, session cookie, PostgreSQL instance, credential and volume. Employees log in directly with their demo accounts. Nexus sessions do not grant backup access. The same Windows host, Docker engine and initial credential file remain common dependencies.

The worker queries the nexus_portal schema in read-only mode instead of calling a user-facing API that increments access counts. It reads bytes from primary SeaweedFS only when the saved copy is missing, corrupt or different. The application uses existing broad source credentials. Before deployment, isolate the worker and provision narrowly scoped read-only credentials. The serving API only queries backup storage.

## Policy

1. Select only PUBLIC documents, which mean shared with authenticated employees in Nexus. Consider only the highest revision. Private documents cannot enter through ranking.
2. Rank eligible critical files first. Within each tier use (1 + log(1 + cumulative reads) + 2 / (1 + whole days since revision / 7)) divided by ((1 + size in MiB) × (1 + 0.25 × log(1 + revisions after v1 in the last 30 days))). This discounts the transfer cost of repeated updates. Break ties by UUID. Greedily fit files under 20 MiB, skipping those too large for remaining space. This limit excludes metadata, database overhead and temporary memory.
3. Verify length and SHA-256. Commit selected bytes, metadata and check time in one database transaction. This small cache uses PostgreSQL bytea to avoid a second multi-store commit problem. The primary remains object-backed. A larger cache would require streaming and separate storage evaluation.
4. Replace missing or changed entries on subsequent scans. A successful catalog scan removes deleted or newly ineligible entries. A failed file check omits the entry and records PARTIAL. A catalog connection failure retains the prior snapshot and flags SOURCE_UNAVAILABLE. Shared files may remain readable until the next successful check or the 24-hour cutoff. Downloads verify revision, expiry and checksum again.

## Limits

Run one synchronizer. A catalog scan is not a live permission check. Revocation during a partition is not immediate. No restricted classifications are allowed. Cache weights and expiry are local choices. Operators can set CONTINUITY_CRITICAL_IDS to comma-separated document UUIDs before startup. The default is empty. Priority never overrides eligibility. See the [synthetic comparison](../cache-benchmark.md).

## Interview prompts

- Why is a successful empty scan different from a failed scan?
- What does the 24-hour cutoff trade for availability?
- How would you keep two synchronizers from publishing snapshots out of order?
