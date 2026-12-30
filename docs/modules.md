# How the modules work together

Think about Maya, an employee trying to check the leave policy and book time off. The normal portal handles both tasks. If Nexus stops, she can read a previously saved policy and queue her request. Meanwhile an engineer needs to know which dependency failed. ChaosMind keeps the employee and engineering paths separate.

## The whole system at a glance

| Capability | Implementation | What it solves |
|---|---|---|
| Employee portal | React 19, TypeScript, Vite, Lucide | Files, profiles, versions, leave and approvals in one interface |
| Nexus backend | Java 21, Spring Boot, Spring MVC, Security, Bean Validation | One authenticated application owns the business rules |
| Primary persistence | PostgreSQL 17, Flyway, JPA/Hibernate, Spring JDBC | Durable metadata, transactions, relationships and retry records |
| File storage | SeaweedFS, S3-compatible API, AWS SDK for Java | Stores original bytes independently of searchable metadata |
| Continuity | Separate Spring Boot process, PostgreSQL, plain HTML/CSS/JavaScript | Serves shared copies and stores deferred leave without a live portal |
| Retrieval and answers | Python 3.12, NumPy, tokenizers, ONNX Runtime, MiniLM and FLAN-T5 Small | Local search and source-checked answers without an external document API |
| Detection | Java, Spring scheduling, HTTP client, Actuator and Micrometer | Tracks timeouts, failure streaks and recoveries |
| Observability | Prometheus, Grafana, OpenTelemetry, Loki, Tempo | Connects state changes with a failed request's logs and trace in the lab |
| Investigator | FastAPI, Pydantic, HTTPX, LangGraph, Uvicorn, psycopg | Collects bounded evidence and records diagnoses and uncertainty |
| Tool interface | Python MCP SDK over stdio, optional Gemini replay | Allows trusted tools to read selected evidence without controlling infrastructure |
| Operations frontend | React, TypeScript, Vite and a FastAPI gateway | Shows health, active incidents, history, evidence and recorded AI usage |
| Verification | Maven Wrapper, JUnit, Mockito, Testcontainers, Playwright, Python unittest, GitHub Actions, JaCoCo | Tests APIs, database behavior, browsers and failure scenarios |
| Local runtime | PowerShell, Docker Desktop, Compose, npm, uv | Starts repeatable environments and keeps test services separate |

## Nexus and the Document Service

**Problem.** People need the correct document version and must not see another employee's private files.

**How it works.** React sends same-origin HTTP requests. Spring Security authenticates the two demo accounts and uses a session. State-changing browser requests need a CSRF token. The server derives ownership from that session. Shared means all authenticated employees. Private means the owner alone. A manager role does not unlock an employee's files.

1. For an upload, the backend validates the file, computes SHA-256 and records a pending upload. An optional UUID identifies a retried operation.
2. The S3 client sends bytes to the local SeaweedFS bucket. The SQL transaction does not stay open for the transfer.
3. Publication stores document and revision metadata and clears the pending entry in one transaction. A failure can leave unreferenced bytes. The journal gives cleanup a record to reconcile. Cleanup is disabled on the shared development bucket.
4. A download checks access and resolves the revision. An older revision inherits the current document policy. Only the owner can append a revision.

**Why split the stores?** SQL is convenient for ownership, joins, version history and transactions. Object storage keeps binary bodies out of the main metadata tables. The cost is coordinating two systems that cannot commit atomically.

**Read the code.** `frontend/employee-portal/src/Library.tsx` and `services/document-service/document-service/src/main/java/com/chaosmind/document/`. Start with `Documents`, `UploadJournal`, `PortalSecurity` and `PortalController`.

## Profiles, leave and approval

**Problem.** A user should submit leave for themselves and a manager should decide only eligible requests.

**How it works.** EmployeeService reads the profile and reporting line. WorkflowService locks the employee row, validates dates and rejects overlap with non-rejected leave. Manager decisions require both the manager role and the direct-report relationship. A conditional update changes only a pending request. Two simultaneous decisions cannot both succeed.

**Why one application?** Sharing a session and transaction boundary simplifies the demo. An outage of that process affects all three functions, motivating a separate continuity service. Start with `TimeOff.tsx` and `WorkflowService.java`.

## Shared snapshots

**Problem.** A backup that calls the unavailable primary on every download cannot help an employee during a portal outage.

**How it works.** The continuity worker queries the primary catalog directly using a read-only connection. It selects the latest shared revisions, puts configured critical files first and scores the rest using usage, freshness, size and revision activity. It greedily fits copies into 20 MiB. Private files never enter ranking.

The worker reuses verified unchanged bytes or fetches selected originals. It checks length and SHA-256 before publishing the snapshot in one backup transaction. The backup page reads its own database. It checks expiry, requested revision and checksum on download.

| Display | Meaning |
|---|---|
| WAITING | No completed catalog check yet |
| SYNCED | Selected copies verified at the reported check time |
| PARTIAL | Some selected bytes could not be verified. Those entries are omitted |
| SOURCE_UNAVAILABLE | The catalog could not be checked. Earlier verified copies may still be available |
| Expired | The 24-hour limit has passed. Downloads and passage reads stop |

A successful empty catalog removes prior copies. A failed scan preserves the last usable snapshot. Revocation during a partition can therefore be delayed. The 20 MiB budget counts file bodies and excludes metadata. The service uses broad source credentials in this prototype. A read-only connection alone cannot enforce least privilege.

**Read the code.** In `platform/continuity-service`, follow `Source → Selection → Synchronizer → BackupController`.

## Local retrieval and grounded answers

**Problem.** An employee may ask about a doctor visit even when the policy calls it medical reimbursement.

1. The backup service checks the snapshot and reads eligible UTF-8 plain text files. It verifies the bytes before extracting overlapping windows of roughly 384 UTF-16 units with 64 units of overlap.
2. Word coverage selects at most 48 candidates. MiniLM converts the question and passages into vectors. Similar directions indicate related meaning. The score weights cosine similarity at 70% and keyword coverage at 30%. The page shows at most ten distinct files.
3. Weak or near-tied matches do not trigger a confident answer. For a strong match, FLAN-T5 Small proposes a short fragment from the top passage.
4. The Java verifier looks for a unique matching source sentence, preserves surrounding qualifiers and builds the citation from the stored ID, revision and line. It withholds unsupported answers. The displayed sentence can still miss context in another paragraph.

The model receives text locally through stdin and cannot change access policy. Each worker has a six-second deadline. Keyword, exact phrase and filename search remain available when inference cannot run. Vectors are computed on demand. This avoids another copy to revoke at the cost of repeated CPU work. A large document can crowd other candidates out of the shortlist.

**Read the code.** `TextExcerpt.java`, `QuestionSearch.java`, `GroundedAnswer.java` and `ai/embeddings/rank.py`.

## Deferred leave and recovery

**Problem.** During a disruption, an employee needs confirmation that their request is saved. A timeout after a successful commit must not create two requests.

The authenticated employee saves a future request to the backup database. The queue and its first audit event commit together. HTTP 202 means saved for delivery. The worker checks readiness at ten-second intervals. When ready, it locks a due row, skips rows another worker holds, and submits the same request UUID. The dedicated recovery credential is limited to the demo employee's leave operation.

Nexus checks eligibility under the employee lock. A matching committed key and payload return the old ID. A changed payload conflicts. New writes still require valid dates and no overlap. Temporary failures retry after 10, 20, 40 and 80 seconds subject to polling. After five recorded unconfirmed attempts, or a permanent rejection, the employee sees a review state. Readiness failures do not consume a delivery attempt.

| Backup status | Next action |
|---|---|
| QUEUED | Wait for Nexus readiness. Keep the receipt |
| RETRY | Wait for the scheduled retry. Avoid creating another operation |
| SUBMITTED | Check the separate manager decision in Nexus |
| REVIEW | Compare the receipt with Nexus before any resubmission |

**Read the code.** `DeferredLeave.java`, `LeaveRecovery.java`, `leave.js`, `PortalController.java` and `WorkflowService.java`.

## Detection, metrics and traces

**Problem.** A failed download can originate in the application, database or object store. A missing monitor can also leave an empty graph.

Three independent HTTP probes check Nexus health, bucket reachability through Nexus and the backup sign-in page. Polls wait five seconds after completion. Three consecutive failures open an incident. Three consecutive successes close it. Invalid readings interrupt streaks. The first failure, detection and resolution have separate timestamps.

Prometheus collects numeric state. Grafana makes trends visible. In the optional storage lab, the OpenTelemetry Java agent connects a request to a trace, Loki supplies a correlated warning and Tempo supplies the matching HTTP 503 span. The detector itself can fail. A missing scrape means loss of visibility. Bucket reachability cannot prove an individual file is readable.

**Read the code.** `platform/incident-detector`, `infrastructure/monitoring` and `infrastructure/lab`.

## Investigator, history, MCP and Gemini

**Problem.** Engineers need consistent evidence during an incident and a way to inspect it after recovery.

FastAPI accepts an incident ID. A fixed LangGraph workflow reads probe values just before failure and at investigation time. Where available it checks the bounded warning and trace. The deterministic assessment identifies one affected probe only when it changed from healthy to unavailable and both peers remain healthy. Otherwise it reports insufficient evidence. A probe identifies a symptom. It cannot prove the underlying cause.

The detector holds recent events in memory. The investigator polls and imports completed eligible lab results into separate PostgreSQL history. Collection is best effort. A current list of `[]` can coexist with previous outages. Additional registered loopback applications get HTTP status monitoring only. Adding an application does not create its business probes or grant tenant isolation.

**MCP** means Model Context Protocol. A local client starts the Python server over standard input and output. Its seven tools list applications, read active incidents, read incident history and details, read investigation history and reports, and compare a baseline. They cannot stop containers or approve leave.

**Gemini** is optional for operator-controlled fictional Nexus reviews. Normal replay makes at most one request. MCP selection allows at most two. The model chooses one of two approved evidence views and the client binds the investigation ID. Only normalized observations are sent. Rules check the finding. There are no automatic retries or paid fallbacks. Use preview unless the operator has verified Free Tier eligibility. The flag alone cannot verify billing.

**Read the code.** `ai/investigator/investigator.py`, `history.py`, `applications.py`, `providers.py`, `mcp_review.py` and `ai/mcp-server/server.py`.

## Operations dashboard, test lab and CI

The React operations dashboard on 18088 reads the investigator on 18087 and live probes on 18085. It distinguishes current signals from archived events. It does not need a Gemini key. The dashboard, investigator and MCP are trusted local engineering tools. Do not expose them to a shared network.

The lab builds JARs from staged sources, generates isolated credentials and random loopback ports, and creates a disposable Compose project. Playwright verifies user flows. A successful scenario saves evidence under `frontend/employee-portal/test-results`. Storage investigations can enter history. Recovery and portfolio reports stay separate. The runner cleans up only its lab.

GitHub Actions runs the Document Service check for pushes and pull requests targeting main. A Java 21 Ubuntu runner restores Maven dependencies and runs the module wrapper through verify. Testcontainers supplies temporary PostgreSQL and SeaweedFS. Failures block a successful check. JaCoCo reports coverage without a gate. Frontend, AI and end-to-end lab checks remain separate. There is no automated deployment.
