# 0021 · Defer employee leave while Nexus is unavailable

## Scope and authority

Only the fictional employee can save a request or read its status. The backup session and CSRF token protect writes. Keep the queue in the backup database independently of document expiry. A 202 response confirms durable storage. The employee chooses this route when Nexus is unavailable. The system does not prevent use while Nexus is healthy.

Both Windows launchers opt in with `-Recovery`. They load the same generated local credential from an ignored properties file. Never log this file or send it to the browser. The worker uses a fixed loopback destination and refuses redirects. The Nexus recovery POST accepts only the dedicated header credential. Only that endpoint is exempt from browser CSRF checks. The receiver fixes the actor to the demo employee. A worker cannot approve leave or select a different identity. A compromised credential could submit leave for this employee. Replace this demo trust model with scoped service authentication and delegated identity before expanding access.

## Delivery and recovery

1. A form UUID identifies an operation. A repeated save with identical dates and trimmed reason returns the same receipt. Different content under that ID returns 409. Editing or reloading the form creates a new operation. Verify the queue first after an uncertain save.
2. Poll every ten seconds. Require the readiness endpoint to return 204 before delivery. A disabled receiver or unreachable database leaves the request queued without spending attempts. A failing unrelated storage service need not block leave.
3. Claim one due row with a PostgreSQL row lock and skip locked rows. Hold the lock through the five-second HTTP timeout. Record each result and audit event in the same backup transaction. A crash before commit can repeat delivery. This keeps the demo simple at the cost of a held database connection and limited throughput.
4. Nexus locks the employee, checks role and reporting eligibility, then looks up the employee and request key before rejecting past dates or overlapping leave. Matching committed retries return the original leave ID even after the leave date passes. The unique constraint and insert share a transaction. The normal portal keeps its existing unkeyed behavior. Manager decisions remain separate.
5. Retry temporary failures after 10, 20, 40 and 80 seconds, subject to polling. A fifth unconfirmed attempt or permanent rejection ends in REVIEW. A lost reply can leave a committed request unconfirmed. An operator must compare the queue and Nexus before further action. The budget counts recorded outcomes. Process crashes can interrupt recording.

## Limits

Fictional data only. The local databases share a host. The reason is stored in plaintext and excluded from status history and the worker's own logs. There is no automatic retention purge, cancellation or manual replay button. Status tracks delivery and excludes later manager decisions. Live permission revocation beyond the two demo accounts requires an identity service.

## Interview practice

- What happens if Nexus commits before the backup process crashes?
- Why must a replay check the request payload before returning an existing leave ID?
- When would you replace the row lock with a renewable lease?
