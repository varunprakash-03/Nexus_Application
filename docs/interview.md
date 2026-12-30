# Technical interview practice

Start with the user problem. Describe one decision, the failure it handles, the test you wrote and the trade-off that remains. Use the answers below as prompts. Adapt them to what you personally implemented and verified.

## Architecture and ownership

### 1. What problem did you solve?

During a portal outage employees can lose access to useful policies and be unsure whether a request was saved. I separated two limited operations from the primary application. The backup serves verified shared files and records leave for later delivery. The engineering side collects evidence so an operator can investigate the incident.

### 2. Why keep the primary backend together?

Documents, employee profiles and workflows share one Spring Boot application, session model and PostgreSQL database. That keeps transactions and authorization straightforward. Continuity and detection need independent processes because they must run while Nexus is unavailable. I would split further only for a clear scaling, ownership or isolation need.

### 3. Is this highly available?

It demonstrates specific application and dependency failures on one machine. The Docker engine, host, power and local credentials are common dependencies. Surviving host failure would require independent infrastructure, identity, replicated storage, restore drills and measured recovery objectives.

### 4. Why PostgreSQL and SeaweedFS?

PostgreSQL stores ownership, revisions and leave relationships. SeaweedFS gives the project an S3-compatible object API locally. The 20 MiB backup uses PostgreSQL bytea so a small snapshot and its metadata can be committed together. I would reconsider streaming and dedicated storage for larger snapshots.

## Data integrity and concurrency

### 5. What if the object upload succeeds and the metadata insert fails?

The pending-upload journal records intent before sending bytes. Publication commits metadata and clears the pending entry together. A failure can leave an unreferenced object. A later reconciliation process can identify candidates for cleanup. Cleanup is disabled on the shared development bucket. I would test crashes at each boundary before relying on it in production.

### 6. Why isn't a checksum enough to authorize a download?

SHA-256 can show that retrieved bytes match the stored digest. It cannot determine whether this user may read the file or whether the copy is fresh. The service separately checks the session, ownership or shared policy, version and backup expiry.

### 7. How do you handle simultaneous leave requests?

Lock the employee row before checking eligibility and overlapping dates. Two writers for one employee then see a serialized decision. A conditional update protects pending manager decisions. For higher concurrency I would measure contention and consider a database exclusion constraint for date ranges.

### 8. How do you prevent duplicate operations?

The client keeps one UUID while retrying unchanged input. The primary scopes the key to the employee and checks the stored payload before returning an existing receipt. Reusing the key with different dates or a different reason conflicts. A fresh key is a new operation and still faces business validation.

### 9. Do you guarantee exactly-once delivery?

No. A timeout can happen after a commit. Retrying with the same key avoids a second business record. If validation rejects delivery or the retry budget is exhausted, the status becomes REVIEW. The operator needs to reconcile uncertain outcomes.

### 10. Why use a database queue instead of Kafka?

The local queue needs durable rows, audit events and modest throughput. A transaction can record a request and its first event together. The worker uses row locking and SKIP LOCKED. It holds a connection during delivery, which limits scale. A renewable lease or broker could reduce that cost but still requires consumer idempotency.

## Permissions and availability

### 11. Can a manager read an employee's private files?

No. The manager's workflow authority is separate from document ownership. The drill checks list visibility, metadata, direct download, history and a version-specific URL. It also verifies that the owner can read the file and the manager can read a shared control file.

### 12. What happens when a shared document is revoked during a network partition?

The backup cannot immediately observe the change. A successful authoritative scan removes ineligible entries. A failed scan retains the previous verified copy until the 24-hour cutoff. Highly sensitive material should be excluded or require fresher authorization. A shorter cutoff trades availability for reduced exposure.

### 13. Why do you need CSRF protection and a separate recovery credential?

Browsers automatically attach session cookies. CSRF tokens protect state-changing browser operations. Machine delivery uses a dedicated secret and a fixed employee operation. That secret is powerful within its scope. I would use managed service identity, encrypted transport and delegated employee authorization outside a local demo.

### 14. How did you select what to cache?

I filter eligibility first, prioritize critical items, then rank by usage and freshness with penalties for size and revision activity. The synthetic stable trace covered all eligible critical document-days and 61.06% of reads. LRU covered 79.35% of reads but 17.14% of critical document-days. The critical set fit the budget, so I would retest with other sizes and distributions.

## AI and observability

### 15. Which models do you use?

MiniLM embeds queries and passages. FLAN-T5 Small proposes a local answer fragment. Java checks the source and constructs the citation. The investigator starts with deterministic rules. Optional operator replay uses Gemini 3.1 Flash-Lite for normalized fictional incident evidence. Employee file contents stay local.

### 16. Why hybrid search and no vector database?

Keywords are good for exact terms. Embeddings can match paraphrases. The bounded snapshot is small enough to score candidates on demand and avoid a separate index that could retain revoked content. The cost is worker startup and a 48-candidate shortlist that can miss useful passages. I would benchmark recall and latency before adding a persistent index.

### 17. How do you prevent hallucinated answers?

The backend withholds weak or ambiguous results and accepts a model fragment only if it can map it to a suitable source sentence. It returns the original sentence and server-owned citation. This limits fabricated wording. It cannot prove the sentence answers the question or covers every exception. A model once suggested a medical record when the source mentioned receipts. The verifier withheld it.

### 18. What is the difference between metrics, logs and traces?

Metrics show how a signal changes over time. A log records an event such as an object-read warning. A trace groups work for one request. Matching the warning and failed span strengthens the evidence, but several underlying causes can still produce the same symptom.

### 19. Why could the active incident list be empty after an outage?

The endpoint reports currently unresolved detector events. Three healthy readings can close an incident. A lab detector also runs separately. For completed incidents inspect the archive. A restarted detector may lose events before the collector sees them, so an empty response is not proof nothing failed.

### 20. What does MCP add? Can any application use it?

MCP gives a client a typed interface to read incident evidence. The operator selects the application and incident. The model cannot issue arbitrary queries or run remediation. A new local service can register a health endpoint. Rich diagnosis still needs service-specific probes and evidence mappings. The trusted local tool server has no tenant isolation.

### 21. How accurate is the diagnosis model?

The rules matched 13 synthetic expectations, including ten abstentions. Two accepted historical Gemini reviews involved the same storage incident. Counting those as two independent cases would inflate the evidence. I would collect held-out faults, compare identical inputs, and report wrong findings, abstentions, unavailable attempts, tokens and latency separately.

## Testing and design extensions

### 22. What did the concurrent benchmark actually measure?

Four separate signed-in sessions used one fictional employee account. Each issued 50 sequential measured downloads per path after five warm-ups. With Nexus stopped, 200 backup downloads matched the original 64 KiB fixture. The measured p95 was 6.27 ms in one local run. It does not establish multi-tenant capacity or an uptime guarantee.

### 23. What does CI catch and what can it miss?

The required Document Service job builds on Java 21 and runs tests against disposable PostgreSQL and SeaweedFS. Failed compilation or tests fail the job. JaCoCo publishes coverage. The job excludes frontend builds, other services and multi-service drills, so those require separate verification.

### 24. What would you improve first for production?

I would isolate credentials and service identities, minimize the backup reader's privileges, enforce retention, protect the operator interfaces, and move availability testing to independent hosts. Then I would measure realistic traffic, snapshot lag and recovery time before promising an availability target.

## Whiteboard rehearsal

Draw the employee, portal, primary PostgreSQL and object store first. Add a separate backup database and worker. Cross out Nexus and trace a shared download. Draw a queued leave submission, restore Nexus and lose its first acknowledgement. Show where the idempotency key is checked. Finish with the detector and investigator. Explain which component sees a symptom and which one owns the business decision.
