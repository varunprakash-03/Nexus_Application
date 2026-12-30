# ChaosMind · Nexus employee portal

ChaosMind is a local resilience lab built around Nexus, a fictional employee portal. It demonstrates how employees can retrieve verified shared files and queue leave during an outage, and how engineers can investigate the incident using read-only evidence.

## Start here

**Open the offline handbook** by double-clicking `docs/index.html` in your checkout. It has copyable commands, local service links, a printable guide and 24 interview questions with expandable answers. No server or sign-in is needed to read it. On GitHub, use the Markdown chapters below.

| I want to… | Read |
|---|---|
| Start the portal and backup on Windows | [Setup, sign-in and troubleshooting](docs/start.md) |
| Connect pgAdmin or DBeaver | [Database settings and read-only SQL](docs/databases.md) |
| Understand the code | [Modules and technology choices](docs/modules.md) · [Architecture diagrams](docs/PROJECT_CONTEXT.md) |
| Show the project | [Guided demo](docs/demo.md) · [Measured results and resume bullets](docs/portfolio.md) |
| Prepare for an interview | [24 technical questions](docs/interview.md) · [Engineering decisions](docs/adr) · [CI](#document-service-ci) |

From the repository root in Windows PowerShell, start the guide with one command.

```powershell
Start-Process .\docs\index.html
```

To edit the handbook, update the Markdown chapters or `docs/handbook/layout.html`. Run `npm.cmd ci --prefix docs/handbook` once and `npm.cmd run build --prefix docs/handbook` after edits. Commit the rebuilt HTML with the sources.

## Phase 8 · Access checks and download benchmark

Run this from the repository root on Windows with Java 21, Docker Desktop in Linux container mode, Node.js and Chrome. Install frontend test dependencies once with `npm.cmd ci --prefix frontend/employee-portal`.

```powershell
.\outage-lab.ps1 -Scenario Portfolio -Build
```

The drill builds both services, starts an isolated Compose project, verifies access rules and times downloads of a fictional 64 KiB document. It stops only the lab Nexus container, checks that backup reads still work, and restores Nexus before teardown. Run again without `-Build` to reuse the staged JARs. Each successful run saves `portfolio.json` under the printed local test-results folder. No API keys or development services are needed.

For concurrent sessions, use `.\outage-lab.ps1 -Scenario Portfolio -Clients 4`. The lab supports 1–8 clients. Each uses a separate signed-in session for the same fictional employee. The default remains one client.

## Phase 7.1 · Automated recovery drill

With Windows Docker Desktop running Linux containers, Java 21, Node, Chrome and the employee portal's Playwright dependencies installed, run this from the repository root.

```powershell
.\outage-lab.ps1 -Scenario Recovery -Build
```

The first run verifies both services and builds isolated JARs. Omit `-Build` to reuse those JARs until the source changes. No development portal, model, API key or personal login is required.

The drill stops the disposable Nexus container, queues leave in Chrome, restarts the backup process and checks that the saved receipt survives. It then restores Nexus and checks both accounts see the same single pending request after replay. Success writes `recovery.json`, `queued.png` and `submitted.png` under the printed local test-results folder. The runner tears down only its own Compose project. See [ADR 0022](docs/adr/0022-recovery-drill.md).

## Phase 7 · Deferred leave requests

For the local fictional demo, use Docker Desktop, Java 21 and two PowerShell windows. If older instances are already running, exit them from their terminals before rebuilding. Recovery uses a separate local credential in ignored `secrets/leave.properties`. Both launchers must use `-Recovery`. Keep the file private.

1. Run `.\continuity.ps1 -Build -Recovery`. Sign in as the demo employee at [Shared backups](http://127.0.0.1:18083/). The manager cannot queue leave.
2. With the portal still offline, save a future leave request using fictional data. Expand **Queued** to see its ID. After an uncertain response, refresh status before trying again. An unchanged form retains its key until success or reload.
3. Run `.\portal.ps1 -Build -Recovery` in the other window. Allow a polling interval of ten seconds after startup. Choose **Refresh status**. **Submitted to Nexus** means received for manager review. Check the request in [Nexus](http://127.0.0.1:18082/).
4. If you see **Check with HR**, inspect the history and check Nexus before submitting again. The worker stops after five failed delivery attempts or a permanent rejection.

The backup stores the leave reason in its own database. Use fictional data only. The page shows the latest 30 requests. See [ADR 0021](docs/adr/0021-deferred-leave.md) for recovery behavior and limitations.

## Phase 6.3 · Answers from saved documents

On a new Windows checkout with Python 3.12 and uv, run `.\ai\embeddings\setup.ps1 -Answers` once to download and verify MiniLM and FLAN-T5 Small. Then run `.\continuity.ps1 -Build`. No Gemini key is needed.

Sign in at [Shared backups](http://127.0.0.1:18083/) and choose **Question about plain text**. For a synchronized fictional shared UTF-8 text file containing “Employees receive 18 days of annual leave.” try “How many days of annual leave do employees receive?” Select **Ask**. Open the cited version to check context. Questions appear in the request URL. Use fictional data only.

Answers quote a saved sentence. A similar passage can still answer a different question. If the system abstains or either model is unavailable, review the retrieved passages or search by filename or exact phrase. For the full local model tests set both `$env:CM_TEST_EMBEDDINGS='true'` and `$env:CM_TEST_ANSWERS='true'` before building. See [ADR 0020](docs/adr/0020-local-answers.md).

## Phase 6.2 · Ask a question about shared backups

On Windows, install the optional local search model once with Python 3.12, uv and curl available. Setup downloads the locked runtime and verified model files. Search runs locally.

```powershell
.\ai\embeddings\setup.ps1
.\continuity.ps1 -Build
```

Sign in at [Shared backups](http://127.0.0.1:18083/). Choose **Question about plain text**. For a fictional shared text file containing “Submit receipts to claim medical reimbursement”, try “How do I get paid back for a doctor visit?” Check the source and revision before relying on a passage. Results are excerpts. The question appears in the request URL, so use fictional data only.

The page indicates keyword fallback if the model is busy or unavailable. Set `$env:CM_TEST_EMBEDDINGS='true'` before a build to include the local model test. See [ADR 0019](docs/adr/0019-hybrid-search.md) for limits.

## Phase 6.1 · Search inside shared backups

Run `.\continuity.ps1 -Build` and sign in at [Shared backups](http://127.0.0.1:18083/) with a backup demo account. Select **Exact phrase in plain text** and enter a phrase from a synchronized fictional UTF-8 plain text document. Use **Download copy** to read the cited version. Select **File name** to search filenames across formats.

Search matches literal text ignoring case. It shows one excerpt per file for up to ten files. A failed catalog check can leave outdated copies visible until the 24-hour cutoff. Use fictional phrases only. The query is in the request URL. See [ADR 0018](docs/adr/0018-backup-passages.md).

## Phase 5.8 · Offline diagnosis evaluation

Run `.\investigator.ps1 -Evaluate` from the repository root with Python 3.12 and uv. Run `.\investigator.ps1 -Test` for the investigator test suite. No API key, Docker or running services are needed for evaluation.

The JSON separates synthetic rule checks, saved lab investigations and historical Gemini reviews. A clean checkout has zero archived observations. Compare `rules_correct` with `with_report` and Gemini `correct` with `attempts`. Check `distinct_incidents` before drawing conclusions from repeated reviews. See [ADR 0017](docs/adr/0017-diagnosis-evaluation.md).

## Phase 5.7 · Operations dashboard

Use Windows PowerShell, Docker Desktop, Python 3.12, uv, Node.js and npm. In one terminal run `.\investigator.ps1 -Port 18087` if the history service is not already running. In another run `.\dashboard.ps1 -Build` and open [ChaosMind](http://127.0.0.1:18088). Use `.\dashboard.ps1` to reuse the built assets and Ctrl+C in its terminal to stop the UI. The employee portal runs separately.

Select an application and use the source filter to separate lab exercises from development events. Click an incident for the timeline, evidence and archived model reviews. AI activity shows recorded tool calls and token totals. Auto controls dashboard refresh only. Applications lets a local operator pause and resume additional HTTP monitors. Register them through the command below. Nexus uses the Java detector on port 18085. An older detector can leave the storage card without a current reading.

With the dashboard and archive running, use `npm.cmd test --prefix frontend/chaosmind-dashboard` for Chrome checks and `.\investigator.ps1 -Test` for backend tests. See [the dashboard design and measurement limits](docs/adr/0016-dashboard.md).

## Phase 5.6 · Monitor another local application

Use Windows PowerShell, Docker Desktop, uv and Python 3.12. Start one history-enabled investigator with `.\investigator.ps1 -Port 18087` if it is not already running. The existing Nexus detector remains independent. Check [registered applications](http://127.0.0.1:18087/applications) or open [Swagger](http://127.0.0.1:18087/docs).

For example, if your fictional orders service already responds at `http://127.0.0.1:8050/ready`, register it once from a second terminal. Substitute your own service name, port and safe, read-only health path. Registration does not start the application.

```powershell
.\investigator.ps1 -Action register -Application orders -HealthPort 8050 -HealthPath /ready
Invoke-RestMethod http://127.0.0.1:18087/applications
Invoke-RestMethod 'http://127.0.0.1:18087/incidents?application=orders'
Invoke-RestMethod 'http://127.0.0.1:18087/incidents/history?application=orders'
Invoke-RestMethod 'http://127.0.0.1:18087/investigations/history?application=orders'
```

The registry persists across restarts. Use `.\investigator.ps1 -Action pause -Application orders` or `.\investigator.ps1 -Action resume -Application orders` to control checks. Omitting application on a read selects nexus. Add the same query parameter to detail lookups. Three consecutive failed HTTP checks open an incident and save a local report. Three successes confirm recovery. No Gemini call is made. The extra monitors use status codes only. [Health rules, security scope and limitations](docs/adr/0015-application-monitoring.md)

To try the isolated orders example without registering anything in your archive, run `.\investigator.ps1 -TestHistory`. The test creates a temporary loopback HTTP service and PostgreSQL temporary tables.

## Phase 5.5 · Gemini Free Tier with MCP

Start the history-enabled investigator and select a completed storage investigation. If it already runs on port 18087, keep it running. Use the same port below. See the setup and storage exercise further down for a fresh checkout.

```powershell
$report = Get-ChildItem frontend/employee-portal/test-results/cm-lab-*/investigation.html |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
$result = Join-Path $report.DirectoryName 'result.json'
.\investigator.ps1 -Replay $result -UseMcp -Port 18087 -Preview
```

Preview checks both local tools and sends zero Gemini requests. For live use, verify the key's project shows Free Tier in [Google AI Studio](https://aistudio.google.com/api-keys). Do not proceed if billing is enabled or uncertain. With a verified free project and fictional data, run

```powershell
.\investigator.ps1 -Replay $result -UseMcp -Port 18087 -ConfirmFreeTier
```

Gemini selects a baseline comparison or the normalized report. A second request assesses the selected evidence. The CLI asks privately for the key when needed. The flag confirms your own billing check. The software cannot verify the tier. HTTP 429 ends the run without retries or paid fallback. [Scope and safety](docs/adr/0014-gemini-mcp.md)

## Phase 5.4 · Connect an MCP client

The local MCP server reads the history-enabled investigation API. It does not need a Gemini key. Use Python 3.12, uv and Docker Desktop. Start the investigator in one PowerShell terminal if it is not already running. For an existing API with history on 18087, use `-Port 18087` on the check and the corresponding client launch argument.

```powershell
.\investigator.ps1
```

In a second terminal run the adapter tests and protocol check. The check needs a running detector and at least one saved investigation from the storage exercise below.

```powershell
.\mcp.ps1 -Test
.\mcp.ps1 -Check
```

The launcher prepares a separate locked environment. In a trusted MCP client add a local **stdio** server named `chaosmind`. Use the absolute executable and arguments printed by these PowerShell expressions from the repository root. Replace the final port if necessary.

```powershell
(Resolve-Path ai/mcp-server/.venv/Scripts/python.exe).Path
(Resolve-Path ai/mcp-server/server.py).Path
'--port'
'18086'
```

The first line is the command. The remaining three lines are separate arguments. The client starts and stops the process. Running `.\mcp.ps1` directly waits for protocol input. No additional network port opens. Only connect clients approved to see this fictional history.

| Tool | Example input |
|---|---|
| `list_applications` | `{}` |
| `get_active_incidents` | `{}` |
| `get_incident_history` | `{"origin":"lab","target":"object-storage","limit":5}` |
| `get_incident_details` | `{"incident_id":"<incident UUID>"}` |
| `get_investigation_history` | `{"incident_id":"<incident UUID>"}` |
| `get_investigation_report` | `{"investigation_id":"<investigation UUID>"}` |
| `compare_baseline` | `{"investigation_id":"<investigation UUID>"}` |

All six incident and report tools accept an optional application field. For example, call `get_incident_history` with `{"application":"orders","target":"http-health"}`. Try asking your client to find the most recent archived Nexus storage incident with a report, compare its probes and identify any prior provider review. Use history for resolved lab incidents. No tool starts a model request or changes application state. [MCP design and limits](docs/adr/0013-mcp.md)

## Phase 5 · Read-only investigation demo

Install Python 3.12 and uv. From Windows PowerShell run the tests to prepare the locked local environment. The demo also needs the outage lab prerequisites below.

```powershell
.\investigator.ps1 -Test
.\outage-lab.ps1 -Scenario Storage -Telemetry -Investigate
```

Open `investigation.html` in the evidence folder printed at completion. Keep it beside the three screenshots and `result.json`. The lab tests the FastAPI routes in process using real disposable telemetry. The mock assessment uses rules. No model key, paid request or separate server is needed.

For a separate development session, start `.\investigator.ps1`. Open [local API docs](http://127.0.0.1:18086/docs). With the detector and Prometheus running, use `GET /incidents` and send `{}` to `POST /investigations/{incident_id}` for an active UUID. An empty list is expected when healthy. The standalone service uses metrics only. Loki and Tempo remain inside the optional lab. Keep the unauthenticated service on loopback. Stop it with Ctrl+C. [Workflow, evidence limits and evaluation](docs/adr/0010-investigator.md)

### Persistent history

With Docker Desktop running, `.\investigator.ps1` starts a separate PostgreSQL history store on loopback port 35432 and the API on 18086. Use `.\investigator.ps1 -Port 18087` when the original server is already running. The database uses its own volume and ignored secrets under `infrastructure/history`. Preserve both. For the database integration tests use `.\investigator.ps1 -TestHistory`. To stop just the store after the API exits, run `docker compose -f infrastructure/history/compose.yaml stop`.

| Request | Purpose |
|---|---|
| GET /incidents | Active development incidents |
| GET /incidents/history?origin=lab | Completed lab incidents. Omit origin for both sources |
| GET /incidents/{incident_id} | Archived event and linked investigation IDs |
| GET /investigations/history?incident_id={incident_id} | Reports for one incident. Omit the filter for all reports |
| GET /investigations/{investigation_id} | Saved readings, rule assessment and provider reviews |

Both history lists accept limit (1–100) and offset. Allow one ten-second poll for new lab results or model reviews. The collector imports local lab files and the detector's recent events. It cannot recover forgotten events. See [archive design and limitations](docs/adr/0012-investigation-history.md).

### Optional model review

After the demo, select the saved evidence. Run the following from the repository root.

```powershell
$report = Get-ChildItem frontend/employee-portal/test-results/cm-lab-*/investigation.html |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
$result = Join-Path $report.DirectoryName 'result.json'
```

With Ollama running locally and `llama3.2:3b` installed, run `.\investigator.ps1 -Replay $result -Provider ollama`. Alternatively start the API with `.\investigator.ps1 -Ollama` instead of the default launcher to include a local review of new incidents. Only one server may bind port 18086.

Gemini 3.1 Flash-Lite is the default for saved reports. Run `.\investigator.ps1 -Replay $result -Preview` offline. Check the key's project shows **Free Tier** in [Google AI Studio](https://aistudio.google.com/api-keys). Only then run `.\investigator.ps1 -Replay $result -ConfirmFreeTier`. This confirms your check. The program cannot determine the billing tier. It reads `GEMINI_API_KEY` or prompts privately for a one-time key. Use fictional data only. Google may use free-tier submissions to improve products. A quota error stops the review.

Starting the API normally still uses the mock. Paid replay is disabled. Never put keys in a command, chat, screenshot, report or committed file.

Read the separate review status, finding, tool sequence and token totals. Only an accepted review exits successfully. An accepted finding of `insufficient` is an abstention. [Provider limits and data flow](docs/adr/0011-model-review.md)

## Phase 4.3 · Reproduce a monitoring, storage or database outage

From Windows PowerShell at the repository root with Docker Desktop, Chrome, Java 21, portal dependencies and a continuity JAR, choose one exercise.

```powershell
.\outage-lab.ps1 -Scenario Monitoring
.\outage-lab.ps1 -Scenario Database
.\outage-lab.ps1 -Scenario Storage
.\outage-lab.ps1 -Scenario Storage -Telemetry
```

The monitoring exercise stops only the lab detector. Expect **Detector scrape** to show **Down** and all three application cards to show **No data**. The runner checks Prometheus directly through Grafana and compares the primary and backup downloads while monitoring is unavailable. It restarts the detector and waits for fresh healthy readings. See [how to interpret missing data](docs/adr/0007-monitoring.md).

The lab creates eight temporary containers with their own network, disposable storage, random loopback ports and generated credentials. It requires enough memory to run three Java services, two PostgreSQL instances, SeaweedFS, Prometheus and Grafana together. The ordinary development stack can keep running. The lab does not depend on it.

Telemetry adds two internal containers, Loki and Tempo, and a checksum-verified OpenTelemetry Java agent. Use a recent Docker Compose with `!override` support. The runner queries both sources through Grafana for the same failed request. It saves the trace ID as evidence. Logs and traces disappear with the lab. [Storage exercise and correlation](docs/adr/0009-storage-observability.md)

For a fresh checkout, prepare the dependencies below. The launcher runs Maven verify on separate copies of the Document Service and detector when their lab JARs are missing. Pass `-Build` after source changes. Build copies remain under the ignored `infrastructure/lab/target` directory. React assets are optional.

```powershell
npm.cmd ci --prefix frontend/employee-portal
Push-Location services/document-service/document-service
.\mvnw.cmd -B -ntp -f ../../../platform/continuity-service/pom.xml -DskipTests package
Pop-Location
```

The last command packages the continuity service without needing the development backup database. Run its separate integration suite with `.\continuity.ps1 -Build` when that database is available. The outage exercise tests the packaged service with a fresh database.

After the run, open the printed folder under `frontend/employee-portal/test-results/cm-lab-*/` for baseline, outage and recovery screenshots plus result.json. The lab removes its own containers and volumes in a finally block. A forced process exit can interrupt cleanup. Inspect the printed project ID before taking any manual action. See [experiment design and timing definitions](docs/adr/0008-database-outage.md).

## Phase 4 · Local Grafana dashboard

Use the latest builds of Nexus and the detector for the storage panel. Restart them in their own terminals with `.\portal.ps1 -Build` and `.\detector.ps1 -Build` after stopping the previous processes. With Docker Desktop running, start the independent monitoring stack from the repository root in PowerShell.

```powershell
.\monitoring.ps1
```

1. Open [Prometheus targets](http://127.0.0.1:19090/targets). Check that incident-detector is UP. Docker Desktop must route host.docker.internal to the local Java process on 18085. A working browser endpoint alone does not establish container connectivity.
2. Open [Grafana](http://127.0.0.1:13000/d/chaosmind/overview). Use admin and the initial password in the ignored file `infrastructure/monitoring/secrets/grafana_admin`. Keep that file private. Grafana stores accounts on its own volume.
3. Check all three state panels and wait a minute for rate graphs. A red detector scrape means Prometheus cannot collect metrics. A blank target panel means the sample is missing or older than 20 seconds. Only fresh observations contribute to service and incident timelines.
4. Prometheus history survives detector restarts. In-memory incident IDs do not. Keep outage exercises in the disposable lab.

Stop monitoring with `docker compose -f infrastructure/monitoring/compose.yaml stop`. This leaves application stores alone. [Dashboard design and limitations](docs/adr/0007-monitoring.md)

## Phase 4 · Local incident detector

With Nexus and the backup service running, use a separate PowerShell window at the project root. Run `.\detector.ps1 -Build` to build, test and launch, or `.\detector.ps1` to reuse the JAR. Ctrl+C stops only the detector in that terminal.

- [Current signals](http://127.0.0.1:18085/api/status) show Nexus Actuator health, bucket access through Nexus and the backup sign-in page independently.
- [Incidents](http://127.0.0.1:18085/api/incidents) lists open incidents followed by up to 100 resolved incidents in memory. A restart clears them.
- [Prometheus exposition](http://127.0.0.1:18085/actuator/prometheus) exposes probe timings by signal, active flags and incident counts.

The detector is local, unauthenticated and read-only. Never expose port 18085 externally. The sign-in probe cannot verify backup freshness or file integrity. See [detection rules](docs/adr/0006-detection.md).

Run the isolated tests without starting the detector or stopping any live services.

```powershell
Push-Location services\document-service\document-service
.\mvnw.cmd -B -ntp -f ../../../platform/incident-detector/pom.xml verify
Pop-Location
```

## Document Service CI

[CI](.github/workflows/ci.yml) runs the **Document Service** check on pushes to `main` and pull requests whose base is `main`. A feature branch push triggers it through an open PR targeting `main`. The job runs for all changed paths so a required check can always report. It verifies the Spring Boot service only. The React build, browser suite, continuity service and deployments are outside this job.

### Run the same checks locally

Use JDK 21, a running Docker Engine with Linux containers and network access for the first downloads. The wrapper supplies Maven. No Compose stack, local passwords or GitHub secrets are needed. Start in the repository root.

Windows PowerShell

```powershell
Push-Location services\document-service\document-service
.\mvnw.cmd --batch-mode --no-transfer-progress verify
Pop-Location
```

Linux

```bash
cd services/document-service/document-service
chmod +x ./mvnw
./mvnw --batch-mode --no-transfer-progress verify
```

From the module directory, use `.\mvnw.cmd test` for all tests without repackaging, or `.\mvnw.cmd -Dtest=UploadFailureTests test` for the Mockito unit suite without Docker. Substitute `./mvnw` on Linux. If Windows locks a running portal JAR, run `test` there and use a separate clean checkout for full verification. Open `target/site/jacoco/index.html` after successful verification. Surefire writes local test results to `target/surefire-reports/`.

### What the runner does

1. GitHub checks out the revision on a fresh Ubuntu 24.04 runner with read-only repository access. For an ordinary PR, the default checkout tests the proposed merge. The workflow does not persist Git credentials.
2. [setup-java](https://github.com/actions/setup-java#caching-packages-dependencies) selects Temurin 21 and restores Maven downloads using the service POM and wrapper properties as cache inputs. A cold cache costs download time. Tests run on every check. Action input paths are relative to the repository root, while shell steps run inside the nested Maven module.
3. The Linux wrapper uses LF line endings and gets execute permission on the runner even when committed from Windows. Maven reads its version from `.mvn/wrapper/maven-wrapper.properties`. The `verify` lifecycle compiles code, runs tests through Surefire, packages the JAR and produces coverage. Compilation errors, failed tests, missing Docker for integration tests or zero discovered tests fail the job.
4. [Testcontainers](https://java.testcontainers.org/test_framework_integration/manual_lifecycle_control/) starts a disposable PostgreSQL 17 and SeaweedFS 4.59 pair per test JVM. Spring receives mapped ports and generated credentials before context startup. Flyway creates the schema. HTTP and transaction tests exercise these real stores. The resource reaper cleans up at JVM exit. Both unit and integration classes use the Surefire `*Tests` convention.
5. [JaCoCo](https://www.jacoco.org/jacoco/trunk/doc/maven.html) instruments the test JVM and builds an HTML report at verification. A successful job uploads only the coverage directory as `document-service-coverage` for seven days. Coverage is informational. There is no minimum percentage.

### First GitHub run and merge protection

The [first run](https://github.com/varunprakash-03/Nexus_Application/actions/runs/52273978049) passed. The [Protect main ruleset](https://github.com/varunprakash-03/Nexus_Application/settings/rules/30697248) now requires an up-to-date pull request with the Document Service check from GitHub Actions, prevents deletion and force pushes, and allows solo merging. The following setup notes are for reproducing the configuration in another repository.

1. Before your first push, confirm the branch is named `main` with `git branch --show-current`. If it is still `master` and you intend to rename it, use `git branch -m main`. Review staged files with `git diff --cached --name-only` and `git diff --cached`. Include both wrapper scripts and the wrapper properties. Keep credentials and local environment files out of Git.
2. After you authorize and push the initial commit to `main`, open **Actions → CI → Document Service**. Check the test summary and build result. Download the coverage artifact from the run summary and open the extracted index.html. A second run with unchanged dependency inputs can demonstrate a cache hit.
3. Once GitHub has seen the successful check, open **Settings → Branches → Add classic branch protection rule** if available. Enter `main`, enable **Require a pull request before merging** and **Require status checks to pass before merging**, then select **Document Service** from GitHub Actions. Save the rule. For solo development leave required approvals off. Optionally require branches to be up to date. Avoid bypasses if the rule should also cover administrators. [GitHub branch protection guide](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-protected-branches/managing-a-branch-protection-rule)
4. Open a test PR targeting `main`. Verify the check appears and merging waits for it. A deliberately failing assertion on that temporary branch should block merging. Revert the assertion and confirm the rerun succeeds. Protection availability depends on repository visibility and plan. No paid infrastructure is required by the project.

## Phase 3 · Shared backups

The worker prioritizes shared documents listed in the optional PowerShell environment variable `$env:CONTINUITY_CRITICAL_IDS` (comma-separated document UUIDs, set before startup). No IDs are configured by default. Recent revisions, read frequency, file size and 30-day update counts also influence selection. See [benchmark results and reproduction](docs/cache-benchmark.md).

Start the primary as described below. In a separate PowerShell terminal at the repository root run `.\continuity.ps1 -Build` once, then `.\continuity.ps1` for subsequent starts. This script starts only the backup database and Java service. Keep Docker running. Use the same fictional login as Nexus in a separate [backup session](http://127.0.0.1:18083/).

1. Upload a fictional Shared file and a Private file through [Nexus](http://127.0.0.1:18082/).
2. Wait for a catalog check after both uploads. The worker starts after two seconds and waits one minute between completed scans. Search by filename on the backup page. Only eligible shared files within the cache budget appear. Refresh via Search.
3. Download the saved revision and compare its hash with the original using Get-FileHash. A successful scan with zero shared files leaves an empty library.
4. The backup service reads primary PostgreSQL directly. Stopping only the portal does not interrupt that connection. Use the automated disconnected-source test below to simulate a source failure safely.

Run `.\continuity.ps1 -Build` to execute the three continuity tests before startup. With both JARs built, Chrome installed, frontend dependencies installed and all three stores running, reproduce the browser check from a fresh root shell.

```powershell
. .\local.ps1
Set-Location frontend\employee-portal
.\node_modules\.bin\playwright.cmd test -c playwright.backup.config.ts
```

The browser test starts temporary servers on 18081 and 18084 using nexus_tests and backup_browser_tests. The Java tests use continuity_tests. All test data is fictional. See [snapshot policy and boundaries](docs/adr/0005-continuity.md).

Use fictional data only. The local Phase 2 build combines React, Spring Boot, PostgreSQL and SeaweedFS. No AI or continuity service runs here.

## Start on Windows

Use Docker Desktop with Linux containers, JDK 21, Node.js and npm. Verified locally with Node 26.15.1 and npm 11.21.3. In PowerShell at the repository root run

```powershell
.\portal.ps1 -Build
```

This starts the two Compose services, installs locked frontend dependencies, builds React, runs Maven verification, packages the UI and starts the JAR. On later runs use `.\portal.ps1` to reuse the JAR. Rebuild after source changes. Press Ctrl+C in its terminal to stop Java. Use `docker compose stop` only when other local sessions no longer need the stores.

Open [Nexus](http://127.0.0.1:18082/). The script generates local passwords in the ignored root .env. Use the matching value without the variable name. Never share that file.

| Username | Local password field | Capabilities |
|---|---|---|
| employee | CM_EMPLOYEE_PASSWORD | Maya Chen can request leave and manage her documents |
| manager | CM_MANAGER_PASSWORD | Sam Rivera can decide Maya's requests and manage his own documents |

The first launch starts with an empty library. The portal uses the nexus_portal PostgreSQL schema to keep it separate from an older service on 18080. The older build lacks authorization. Stop it before using sensitive data and keep all data fictional. The original schema remains in place. V3 assigns existing demo documents to employee within each migrated schema. Files stay in the same development bucket under random keys. Schemas provide logical separation only.

## Five-minute demo

1. Sign in as employee. Upload one private text file and another with Shared access.
2. Select the private filename, upload a revision, then download version 1. Search by filename and inspect each SHA-256 value.
3. Open My profile, then Time off. Submit a future request. Overlapping pending or approved dates are rejected.
4. Sign out and sign in as manager. Verify the private document is absent. Download the shared document. Approve or reject the pending request.
5. Return as employee to check the final decision. The portal refreshes on tab entry.

## Development and verification

With Docker services running, use a new shell from the repository root. The browser test uses installed Chrome and launches a temporary JAR on port 18081.

```powershell
. .\local.ps1
Set-Location services\document-service\document-service
.\mvnw.cmd verify
Set-Location ..\..\..\frontend\employee-portal
.\node_modules\.bin\playwright.cmd test
```

The browser suite uses the persistent nexus_tests schema and shared development bucket. Document Service Maven tests use disposable containers. The rollback test intentionally causes a database error. For frontend development run `npm.cmd run dev` in frontend/employee-portal while the packaged server runs on 18082. Standalone Maven uses existing dist assets when present. Use the root build script for a fresh integrated artifact.

## API

GET /api/csrf provides the token for X-CSRF-TOKEN on POST. Send form fields username and password to POST /api/login, retain the session cookie and refresh the token after login. POST /api/logout ends the session. GET /api/me returns the profile.

- GET or POST /api/documents lists or creates files. Use q, mine and page for search. Upload the multipart file field with visibility PRIVATE by default or PUBLIC for signed-in employees. Limit 5 MiB. Names start with an ASCII letter or digit and allow letters, digits, spaces, dots, underscores and hyphens up to 150 characters.
- GET /api/documents/{id} returns current metadata. Append /download for verified bytes. GET or POST /api/documents/{id}/versions lists or appends revisions. Append /{number} or /{number}/download for a specific revision. Pages hold up to 25 rows. Both POSTs accept a UUID Idempotency-Key.
- GET or POST /api/leave lists visible requests or accepts starts, ends and reason. Dates use YYYY-MM-DD and server validation uses UTC. POST /api/leave/{id}/decision accepts outcome APPROVED or REJECTED.

Read [storage](docs/adr/0001-document-storage.md), [recovery](docs/adr/0002-upload-reconciliation.md), [concurrent revisions](docs/adr/0003-revisions.md) and [portal decisions](docs/adr/0004-portal.md). Cleanup is report-only by default. Keep deletion disabled in the shared development bucket.
