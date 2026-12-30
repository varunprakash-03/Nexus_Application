# ChaosMind engineering portfolio

**Can employees keep working when Nexus stops?** The lab checks two operations. Employees can download a previously synchronized shared document. They can also save a leave request and get a receipt while the primary portal is down. Restoring Nexus delivers the request for manager review.

[Architecture diagrams](PROJECT_CONTEXT.md) · [Download drill](../frontend/employee-portal/tests/portfolio-drill.mjs) · [Leave drill](../frontend/employee-portal/tests/recovery-drill.mjs) · [CI workflow](../.github/workflows/ci.yml)

## Reproduce the demo

Use Windows PowerShell from the repository root, Docker Desktop with Linux containers, Java 21, Node.js and Chrome. Use fictional data only. The lab creates fresh credentials and loopback ports. No hosted model or production endpoint is involved.

```powershell
npm.cmd ci --prefix frontend/employee-portal
.\outage-lab.ps1 -Scenario Portfolio -Build
.\outage-lab.ps1 -Scenario Recovery
```

1. Show the [employee data paths](PROJECT_CONTEXT.md#employee-and-recovery-paths). Point out that the primary still owns the original revision and the backup holds a bounded copy.
2. Open the first run's `portfolio.json` in the printed evidence directory. Compare the private-file checks with the successful shared download. Show the three arrays of elapsed times. The outage stops the application while leaving both databases and object storage running.
3. Open the second run's `queued.png` and `submitted.png`. The request survives a backup restart. Compare `managerVisibleRequests` and `repeatedKeyMatched` in `recovery.json`. A manager must still decide.
4. For the investigation walkthrough, run `.\investigator.ps1 -Evaluate` with Python 3.12 and uv installed. Explain why recovered incidents disappear from the active list. Historical counts depend on local archives. This step makes no provider requests.

## Access checks

The Portfolio scenario makes 19 assertions against fresh applications with an employee, a manager and unauthenticated clients. A failed assertion fails the run. The checks include positive controls so denying every request cannot pass.

| Boundary | Expected behavior | Checks |
|---|---|---:|
| Primary and backup authentication | Anonymous clients cannot download the shared file | 2 |
| Primary ownership | Owner can read private bytes. Manager can read shared bytes but cannot list or access private metadata, downloads, history or an old revision route | 7 |
| Workflow authority | CSRF protection applies to leave. An employee session cannot authorize the recovery endpoint. A manager cannot read the backup inbox | 3 |
| Snapshot and search | Only the shared file appears. A private ID is unavailable. Shared phrase search succeeds. A private marker produces no passage or answer | 5 |
| Nexus stopped | Private content remains unavailable and anonymous access remains denied | 2 |

These are regression checks for specified behavior. The lab has two demo accounts. It does not evaluate tenant isolation, credential rotation, immediate revocation or adversarial traffic. The backup models are absent in this Compose scenario, so the question check exercises fallback retrieval. [Local answer tests](adr/0020-local-answers.md) run separately.

## Local download measurements

Each cell gives **p50 / p95 in milliseconds** from one disposable project. Each path uses five warm-ups followed by 50 sequential downloads of the same 65,536-byte fixture. Playwright measures from request start through reading the full body. Status and exact bytes are checked on every response. The timer excludes byte comparison, login, initial synchronization, container startup and teardown. Percentiles use nearest ranks 25 and 48.

| Run | Nexus healthy | Backup with Nexus healthy | Backup with Nexus stopped |
|---|---:|---:|---:|
| 1 | 8.76 / 10.59 | 2.66 / 4.28 | 2.62 / 3.66 |
| 2 | 8.63 / 10.09 | 2.83 / 3.71 | 2.44 / 3.73 |
| 3 | 8.41 / 10.43 | 2.72 / 4.33 | 2.42 / 4.83 |
| 4 | 8.91 / 10.76 | 2.79 / 5.38 | 2.74 / 3.80 |

All four local reports recorded 19 passing checks and 50 matching downloads per path, including 200 measured downloads while Nexus was down. Runs 2 and 3 used a combined shell command that returned a nonzero status despite saving both reports. Run 4 repeated the documented launcher with a fresh build and confirmed exit code 0.

The clients used local Docker port forwarding and established sessions. Nexus reads object storage and records access. The backup reads PostgreSQL bytes and checks the digest. The fixed order and warm cache limit comparisons. These measurements describe a single client and file size. They cannot establish sustained throughput, availability over time or production latency.

## Four concurrent sessions

Run this after the first build. Use `-Build` again after service code changes.

```powershell
.\outage-lab.ps1 -Scenario Portfolio -Clients 4
```

One additional lab run used four independently authenticated sessions for the same demo employee. Each client completed five warm-ups and then 50 sequential reads per path, with the four clients running together. The same 64 KiB file was used throughout. All 19 checks passed. Each row pools 200 timed reads across clients.

| Path | Verified | Median ms | p95 ms | Downloads per second |
|---|---:|---:|---:|---:|
| Healthy Nexus | 200/200 | 11.65 | 17.60 | 318.0 |
| Healthy backup | 200/200 | 4.80 | 8.34 | 723.0 |
| Backup with Nexus stopped | 200/200 | 4.20 | 6.27 | 841.6 |

Throughput divides verified sample count by the elapsed time for the concurrent batch, including client verification and disposal. Warm-ups and login are excluded. These short runs share an account, machine, object and cache. The observed difference between healthy and outage timings cannot establish that an outage improves performance.

## Other measured outcomes

- [Recovery](adr/0022-recovery-drill.md) took 9.677 seconds in the original drill and 9.693 seconds in the UI verification run. Both measurements include startup and polling. Both users saw one pending record after replay.
- [Cache policy](cache-benchmark.md) covered all eligible critical document-days on a synthetic stable trace while covering 61.06% of reads. LRU covered 79.35% of reads and 17.14% of critical document-days. The trace's critical files fit inside the budget.
- [Diagnosis](adr/0017-diagnosis-evaluation.md) matched 13 synthetic rule cases, including ten expected abstentions. Both historical Gemini receipts concerned one storage incident. That sample cannot establish general model accuracy.

## Interview questions

**What keeps a private file out of an answer?** The snapshot worker selects shared documents before ranking. The serving application checks authentication, expiry and digest before retrieving text. The model never grants access. Revocation during a partition may take up to the 24-hour expiry window.

**How can delivery happen twice without creating two requests?** The employee ID and operation key identify the primary write. Nexus checks the committed payload while holding the employee lock. A repeated matching payload returns the stored ID. Changed content conflicts. The lab repeats the operation after commit, and a separate queue test simulates an uncertain acknowledgement.

**What would you test next?** Vary file size and request concurrency, randomize phase order, and measure synchronization lag. Include revocation while disconnected. Test held-out incidents before drawing conclusions about diagnosis quality.

## Resume bullets

- Built a Java 21 and PostgreSQL continuity service with shared-only snapshots, checksum verification and a 20 MiB selection budget. Automated 19 access and fallback checks in isolated Docker environments.
- Implemented durable deferred leave with bounded retries, audit events and actor-scoped idempotency. Verified that a backup restart and duplicate submission produced one pending manager request.
- Integrated a read-only FastAPI and LangGraph investigation workflow with Prometheus, Loki, Tempo and local MCP tools. Evaluated deterministic findings on 13 synthetic cases including ten required abstentions.

## Release boundary

GitHub Actions runs the Document Service Maven verification and publishes JaCoCo coverage. The portfolio drills run locally. Before broader deployment, isolate snapshot credentials, replace demo identities, secure service-to-service transport and define retention for queued requests. This single-host lab has no automated deployment.
