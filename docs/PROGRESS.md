# 2026-12-28 · Phase 1

The existing nested Maven project compiled on Temurin 21.0.13.1. Git 2.49.0, Docker client and Linux engine 29.9.3 and Compose 5.7.0 verified. Compose started PostgreSQL 17 and SeaweedFS 4.59.

PostgreSQL rejected the JVM's Asia/Calcutta zone. Dot-sourcing local.ps1 now sets JAVA_TOOL_OPTIONS to include UTC for Java processes in that shell. Maven verify packaged the Boot 4.2.1 JAR with three tests passed and none skipped. HTTP tests exercised upload, list, metadata, checksum, download, access count, invalid path, negative page and missing ID. Nonblocking warnings included package feed metadata HTTP 401 and Mockito agent loading.

## Phase 1.2 · Upload recovery

V2 adds pending_uploads. ADR 0002 describes atomic publication and scheduled reconciliation. Reporting is enabled by default, deletion is opt-in. Offline Maven verify passed 10 tests with zero failures, errors or skips. Real PostgreSQL exercised rollback and sequential claim exclusion. Mocked storage exercised failures, corrupt reads and retryable deletion. No live object deletion or concurrent race test was performed.

## Phase 1.3 · Concurrent revisions

Added append, paginated history, revision metadata and verified historical download. ADR 0003 explains parent locking. Offline Maven verify passed 12 tests, zero failures, errors or skips. Concurrent HTTP appends returned distinct revisions 2 and 3 with correct bytes. A separate PostgreSQL test observed a cleanup claim blocked by a publishing transaction, then succeeding after rollback. No live object deletion was performed.

## Phase 1.4 and Phase 2 · Nexus portal

V3 adds authenticated employee profiles, private and shared document access, upload reservations and leave decisions. EmployeeService and WorkflowService run in the same JAR. See ADR 0004. The React portal is built with TypeScript and Vite.

Maven verify passed 15 tests. Chrome passed one combined desktop and mobile workflow covering login, upload, revision, historical download, profile, leave submission, private file filtering, rejection and sign-out. The backend suite covers approval and CSRF rejection. The packaged portal returned 200, anonymous document listing returned 401 and health reported UP on 18082.

The older service on 18080 was left running. Use portal.ps1 with the separate nexus_portal schema. Earlier tests wrote fictional rows to the original schema before test isolation. Current tests use nexus_tests. The S3 bucket is shared. Keep cleanup in report mode.

Next, test lease takeover after interruption, then design Phase 3 synchronization and authorization freshness. No external deployment or AI work yet.

## Phase 3 · First independent snapshot

Added platform/continuity-service, the continuity-db Compose profile service, local launcher and shared backup browser. Three Maven tests passed including expired snapshots, checksum rejection, private exclusion and authenticated HTTP download with a deliberately unreachable source. A Chrome test passed with two temporary processes, real storage and isolated schemas. It verified that only the shared upload appeared and that downloaded bytes matched. Live startup returned SYNCED with no eligible files, login 200 and anonymous JSON access 401. Nexus remained UP throughout the final checks.

No destructive outage was injected. The serving and synchronization code currently share a process and primary credentials. Next, split source privileges, test interrupted takeover and benchmark selection against baselines before extending the cache. See ADR 0005.

## Phase 3 · Cache evaluation and retry fencing

Added optional critical document IDs, a 30-day revision penalty, and a [seven-policy replay](cache-benchmark.md). Critical-first LRU won on rotating demand among bounded policies retaining all critical files. Adaptive reduced transfers. No critical IDs were assigned to the running demo.

Nexus passed 16 tests including expired reservation takeover and rollback of a delayed writer. Continuity passed five tests and the two-server browser test passed. Windows locked the original running JAR during repackaging. Restarted the backup service from a separate runtime copy and verified SYNCED, login 200 and Nexus UP. Next, narrow source credentials and verify isolation before Phase 4.

## Document Service CI foundation

The CI workflow targets pushes and pull requests to main. One read-only Ubuntu 24.04 job uses Temurin 21, Maven caching and the module wrapper to verify the backend. The stable check name is Document Service. Surefire runs all *Tests. IntegrationEnvironment supplies disposable PostgreSQL 17 and SeaweedFS 4.59 instances with generated credentials. This supersedes the earlier Maven test setup using nexus_tests. The browser suite still uses that schema. JaCoCo HTML is an informational artifact with seven-day retention. There is no deployment step.

Verified in a clean temporary Windows copy without .env or frontend assets to avoid the running JAR lock. All 16 tests passed, none skipped. JaCoCo reported 205/224 lines and 46/52 branches. An Ubuntu Temurin 21 container ran the Linux wrapper and six unit tests successfully. actionlint passed. Two separate intentional failures in scratch files returned exit code 1 for a failed assertion and a compilation error. The portal health endpoint and backup login remained available.

At setup the repository had no commits, no remote and an unborn master branch. No branch rename, push, hosted run or GitHub settings changes were made. After the first authorized push to main, verify the hosted Linux integration run and coverage download, then require Document Service on main. See the README for branch protection and reproduction steps.

## Protected main and Phase 4 detection

Initial commit 5bae46f reached main. GitHub Actions run 52273978049 succeeded and published the coverage artifact. Verified active ruleset 30697248 on main with mandatory PR, zero review approvals, strict Document Service check from GitHub Actions, deletion and force-push protection. Branch protection was verified via the API. A live blocked PR has not been tested.

On feature/incident-detector, three Maven tests passed. Local startup on 18085 reported both checks healthy, empty incident history and per-target Prometheus samples. Real local applications stayed online. The transient failures, relapse and HTTP faults used isolated tests. No detector CI job yet. Phase 3 credential narrowing remains outstanding. Next, add a Prometheus scraper and test loss of the detector itself.

## Phase 4 · Monitoring

Opened [PR 1](https://github.com/varunprakash-03/Nexus_Application/pull/1) for ca1e721. The required Document Service check passed in run 52435417634. The local dashboard follow-up adds a state gauge, sample timestamps, Prometheus configuration and a seven-panel Grafana dashboard. Four detector tests passed. Both application endpoints were offline during the local check. Independent incidents opened about ten seconds after the first failures.

Compose configuration, provisioning YAML and seven PromQL expressions passed static validation. Docker Desktop startup was blocked by automatic approval review. Container reachability, live Grafana rendering and loss-of-scrape behavior still need verification. See ADR 0007.

## 2026-12-29 · Live monitoring verification

After Docker Desktop was started manually, the incomplete Nexus JAR was rebuilt with 16 passing tests. The original Nexus and backup sign-in incidents resolved automatically at 02:51:00 and 02:51:10 UTC respectively. Backup synchronization reported SYNCED. Prometheus reached the detector through host.docker.internal. Grafana 13.4.1 returned live values for all seven queries. Chrome verified both healthy states, clear incidents and a corrected 0–100% failure axis. The scraper started after the recovery, so earlier incident history is only in the running detector. Loss of the scrape target remains a separate exercise.

## Phase 4.1 · Primary database outage

Four detector tests and three isolated outage runs passed on Windows Docker Desktop. Times in milliseconds include Docker control and polling delays as described in [ADR 0008](adr/0008-database-outage.md).

| Run | Detection | Backup download | Recovery | Primary download during outage |
|---|---:|---:|---:|---|
| Initial | 17536 | 48 | 12615 | Unchecked |
| Expanded assertions | 17348 | 50 | 14096 | 503 |
| PowerShell launcher | 13565 | 49 | 31609 | 503 |

Every run confirmed a single resolved Nexus incident, a matching shared file, private download 404, a healthy backup login and resumed synchronization. The expanded assertions also wait for Grafana's incident timeline. No lab containers or named lab networks remained, and both development probes stayed healthy at final verification. The cause of the recovery-time variation is unmeasured. Test object storage loss next.

## Phase 4.2 · Storage availability and correlated telemetry

On 2026-12-29 the wrapper verified 16 Document Service tests and four detector tests with zero skips. All three isolated lab runs passed. Measurements include Docker and polling time.

| Scenario | Detection (ms) | Backup download (ms) | Recovery (ms) | Actuator / storage HTTP |
|---|---:|---:|---:|---|
| SeaweedFS | 17897 | 49 | 25329 | 200 / 503 |
| SeaweedFS with telemetry | 18372 | 52 | 25646 | 200 / 503 |
| PostgreSQL regression | 13650 | 54 | 20752 | 503 / 200 |

Each run verified one resolved incident, primary download 503 during the outage, a byte-matched shared backup, private 404 and successful primary download after recovery. Profile and document metadata stayed available during storage loss. The Grafana API returned a matching Loki warning and HTTP 503 Tempo trace for the same request. The Explore links were not manually tested. See [ADR 0009](adr/0009-storage-observability.md).

No lab containers or networks remained. Both existing development probes stayed healthy on the older builds. Next test detector scrape loss in isolation.

## Phase 4.3 · Detector outage

On 2026-12-29 the isolated Monitoring exercise passed. Grafana showed Detector scrape Down and all three application cards showed No data after 4,662 ms. Prometheus still answered queries, reported one failed scrape target and returned no current probe states. Nexus and bucket health returned UP. Both authenticated downloads matched the shared fixture during the gap.

After the runner restarted the detector, the scrape and three healthy cards returned in 4,986 ms. The new detector reported no incidents. The timing includes Docker commands and dashboard refreshes. Restart clears incident memory, so this result cannot establish what happened throughout the gap. See [ADR 0007](adr/0007-monitoring.md).

## Phase 5.1 · Local investigation baseline

On 2026-12-29 six FastAPI tests passed. Two disposable SeaweedFS exercises returned the expected mock assessment with healthy and unavailable Prometheus readings, a Loki warning and a matching Tempo 503. Both recovered. The second run saved the offline report automatically. Chrome checked the report layout and outage image link at 375 and 1280 pixels. The standalone docs and incident list returned HTTP 200.

The local workflow uses a single pre-failure reading and fixed rules. No external model was called. These exercises verify telemetry integration only. Provider selection, usage controls, model tool calling and independent evaluation remain open. See [ADR 0010](adr/0010-investigator.md).

## Phase 5.2 · Optional provider reviews

Thirteen tests passed, including rejection of unapproved spending, unsupported diagnoses and invalid tool calls. A saved SeaweedFS incident exercised both replay adapters using simulated HTTP responses. The launcher rejected OpenAI without the paid opt-in. Ollama was unavailable on loopback. No live inference, paid call or accuracy measurement occurred. See [ADR 0011](adr/0011-model-review.md).

OpenAI is now the preferred replay provider. Offline preview on a saved storage incident showed three probe comparisons and both evidence flags. All 15 tests passed, including simulated hidden key entry and preview without provider access. Live verification still needs a local key and explicit paid invocation.

Gemini 3.1 Flash-Lite subsequently became the default replay provider. All 18 offline tests passed, including a simulated quota error without fallback. A storage report preview showed one allowed request. Live verification needs a confirmed Free Tier project and key.

## Phase 5.3 · Local investigation archive

The operator reported a successful Gemini review of the storage incident using 93 input and eight output tokens. Recorded the supplied result separately with operator provenance. No additional model call was made.

The initial PostgreSQL import and the new API startup each showed 13 incidents and three investigations. HTTP checks on 18087 showed 11 lab incidents, two resolved development incidents and zero active incidents. The storage investigation linked to the operator review. The existing API on 18086 remained available.

On retry, all three PostgreSQL integration tests and 18 offline regression tests passed. Temporary tables covered repeat imports across API sessions, review linkage, rollback on invalid input and preserving resolution when older events arrive. The database container was not restarted.

## Phase 5.4 · Read-only MCP tools

Six local adapter tests passed. An SDK client launched the server over stdio, discovered and called all six tools against the history API on port 18087 and verified rejection of four disallowed requests. The live detector had zero active incidents. The archive returned 11 lab incidents and three investigations. A separate call verified the previously reported Gemini finding with operator provenance and only the storage probe changing. No model was called. Editor integration and autonomous Gemini tool selection remain untested. See [ADR 0013](adr/0013-mcp.md).

## Phase 5.5 · Free Tier tool selection

Paid replay disabled. Both simulated Gemini choices succeeded through the local MCP server and the saved storage incident. The investigator suite passed 24 tests, including mismatched evidence, unexpected arguments, missing consent and quota exhaustion. Six MCP adapter and three PostgreSQL tests passed. Preview performs local reads only. No live Gemini tool selection was performed. See [ADR 0014](adr/0014-gemini-mcp.md).

The operator subsequently reported a live accepted storage finding through get_investigation_report. The two Gemini requests used 172 input and 27 output tokens.

## Phase 5.6 · Multi-application monitoring

The local registry and per-application reads are running on 18087. Migration preserved 13 incidents, three investigations and two reviews. The older service on 18086 was left running. Five PostgreSQL tests, 27 investigator tests and eight MCP tests passed. The seven-tool stdio check passed against the updated server. The Nexus preview sent zero provider requests.

A temporary fictional orders service exercised 200, 503, redirect, recovery, pause, resume and automatic sampling. Tests advanced observation times to exercise streaks without waiting for real polling intervals. A different application could not retrieve an incident or report under the wrong name. No extra persistent service was registered. Monitoring additional apps currently covers HTTP status only. See [ADR 0015](adr/0015-application-monitoring.md).

## Phase 5.7 · Operations dashboard

React and TypeScript built successfully. Vite warned about Lucide's use client directives. Chrome at 1440 and 390 pixels verified archive filters, navigation, evidence, AI activity and totals of 13 incidents, three investigations and 300 recorded tokens from two reviews. A mocked second app exercised switching, pause, resume and the stale-data guard. All 30 investigator tests passed, including three dashboard API tests. The live detector supplied two probes and no storage reading. No model was called. See [ADR 0016](adr/0016-dashboard.md).

## Phase 5.8 · Offline diagnosis evaluation

All 34 investigator tests passed. The rules matched 13/13 synthetic labels, including ten abstentions. Echoing the alarm matched 3/13. Eight local outages had independent labels. Three had saved investigations, all storage, and the rules matched all three. Three older runs lacked labels. One detector control recorded no incident.

Both archived Gemini reviews matched the same storage incident. One operator receipt and one replay recorded three requests and 300 tokens combined. Evaluation sent zero model requests. General model accuracy, root cause accuracy, latency and billing remain unmeasured. See [ADR 0017](adr/0017-diagnosis-evaluation.md).

## Phase 6.1 · Shared backup passage search

Java 21 Maven verify passed all seven continuity tests against the isolated test schema. Coverage included unauthenticated requests, primary outage, replacement, expiry, revocation, corrupt content, malformed UTF-8 and Unicode excerpt boundaries. Headless Chrome at 390 and 1440 pixels used mocked responses to check safe text rendering, revision links and switching modes. No live portal upload or provider call was made. Exact phrase search covers plain text only. See [ADR 0018](adr/0018-backup-passages.md).

## Phase 6.2 · Local hybrid search

Verified the pinned MiniLM files and locked Python environment. Java 21 Maven verify passed ten tests with the local model enabled. Hybrid ranking found the intended file first for three fictional paraphrases about medical reimbursement, vacation approval and password rotation. Keyword-only ranking retrieved none. This small regression set cannot predict real-world accuracy. Chrome checked question mode and revision links with simulated responses at 390 and 1440 pixels. No hosted inference or live upload was used. See [ADR 0019](adr/0019-hybrid-search.md).

## Phase 6.3 · Source-checked local answers

Verified the FLAN-T5 Small assets. Java 21 Maven verify passed 14 tests with both models enabled. An authenticated HTTP test returned a fictional 18-day leave sentence and checked removal on the next sync. The local model proposed an unsupported medical record for a reimbursement question. The verifier withheld the answer. Headless Chrome at 390 and 1440 pixels checked simulated supported and insufficient responses, escaped text and revision links. No live employee upload or hosted inference was used. These checks do not establish general answer accuracy. See [ADR 0020](adr/0020-local-answers.md).

## Phase 7 · Deferred employee leave

Added opt-in recovery, durable receipts, audit events, readiness polling, retry limits and Nexus replay protection. Java 21 Maven verify passed 17 Nexus tests with Testcontainers and 18 continuity tests with both local models. Windows locked the original portal JAR during packaging, so the successful Nexus verification used a separate copy of the source and POM under ignored target output. The launcher now runs a copy of the JAR.

Tests covered authenticated CSRF enforcement, access restrictions, changed payloads, repeated delivery, retry exhaustion and a temporary HTTP receiver switching from unavailable to ready. Chrome at 390 and 1440 pixels verified unchanged form retry keys and the queue display using simulated responses. Both PowerShell launchers and the credential helper parsed successfully. The existing portal was left running. No full two-service outage drill or deployment was performed. See [ADR 0021](adr/0021-deferred-leave.md).

## Phase 7.1 · Automated recovery drill

On 2026-12-30 the disposable Docker drill passed. Chrome saved leave with Nexus stopped. The queue survived a backup process restart. One delivery was confirmed 9,677 ms after starting Nexus. A repeated employee submission under the same key returned the original ID. Employee and manager views each showed the same single pending request. This was one observation and did not simulate a dropped acknowledgement.

The isolated Java 21 build passed 17 Nexus and 15 continuity tests. Three optional local model tests were skipped. The lab now uses a temporary test database, generated credentials and UTC. An earlier build attempt started the development continuity database. After verifying no other connections it was returned to its prior stopped state. The successful drill left no Compose project containers, networks or labelled volumes. Two screenshots and recovery.json remained in ignored local test output. See [ADR 0022](adr/0022-recovery-drill.md).

## Phase 8 · Portfolio evaluation

Four isolated reports each passed 19 authorization and fallback assertions. Each run verified 50 timed downloads per path after five warm-ups using one 64 KiB fixture and one client. All 200 timed backup downloads during Nexus downtime matched the fixture. Per-run outage p95 ranged from 3.66 to 4.83 ms. This local test leaves storage and both databases running.

The combined shell command for runs 2 and 3 returned a nonzero status after saving both reports. A fresh standalone build and drill exited 0. All 17 Nexus and 18 continuity tests passed with local models enabled. CI and deployment settings stayed unchanged. See the [benchmark, demo and interview guide](portfolio.md) and [architecture diagrams](PROJECT_CONTEXT.md).

## Phase 8.1 · Developer handbook and concurrent downloads

Added an offline [handbook](index.html) with Windows setup, pgAdmin and DBeaver connections, system walkthroughs, a guided demo and 24 interview prompts. Validated the SQL examples in a disposable PostgreSQL 17 instance against the project's schema scripts. Tested first startup, empty demo login repair and repeat startup using a temporary configuration. The handbook and backup pages were checked at 390 and 1440 pixels. The database clients themselves were not launched.

One Portfolio run used four authenticated sessions for the same employee. All 19 checks and 600 measured 64 KiB downloads passed. The outage path accounted for 200 downloads at 6.27 ms p95. A fresh build passed 17 Nexus and 18 continuity tests with local models enabled. The updated backup page passed the isolated recovery drill in Chrome. Delivery was observed 9.693 seconds after starting Nexus with one pending request visible to the manager.
