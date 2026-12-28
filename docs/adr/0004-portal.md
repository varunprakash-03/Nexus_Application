# 0004 · Sessions, document access and upload retries

Nexus uses one local Spring Boot process. EmployeeService and WorkflowService share the session and database with documents. React is bundled into the JAR. Separate services would require service identity and additional deployment and network failure handling. Extract them when independently simulating their failures becomes necessary.

## Identity and access

Spring Security authenticates two in-memory accounts using BCrypt hashes computed from local environment values. The database holds fictional profiles and reporting lines. Session cookies and CSRF tokens protect same-origin requests. Only a manager can reach the decision handler, and its conditional SQL update checks the direct report relationship and pending state. The demo manager has no supervisor and cannot submit leave. The employee row lock serializes checks for overlapping dates.

The server derives document ownership from the session. PRIVATE is owner-only and PUBLIC means all signed-in employees. History inherits the current document policy. Only owners can append. This policy has no per-person grants or revocation screen. Before real deployment replace demo accounts with managed identity, add TLS, login throttling and audit controls.

## Retry contract

The optional Idempotency-Key header accepts a UUID. The portal supplies it for both upload endpoints and keeps it while retrying in the open form. Changing file or visibility starts a new request. Reopening the form or refreshing resets the key.

Before object storage, PostgreSQL reserves (actor, request ID). The fingerprint includes target, access, filename, SHA-256 and declared content type. In-flight duplicates or different payloads return 409. A completed repeat returns 201 and the same revision and Location. Mutable parent fields such as access count can change. Without the header each POST is independent.

The two-minute lease lets a retry replace an interrupted attempt. Publication updates the request using the attempt's object key in the metadata transaction. Losing the lease rolls back publication. Failed attempts can leave bytes for ADR 0002 cleanup. Completed request records currently have no expiry. Neither crash recovery nor exactly-once network delivery is guaranteed.

## Interview prompts

- Why check both manager role and reporting relationship?
- Why does a unique request ID alone fail to detect reuse with different content?
- How does the final object key comparison prevent a delayed writer from publishing?
