# Run ChaosMind on Windows

Start with **Nexus**, the employee portal. Once you can upload a document, add the backup service. Monitoring, AI and the outage lab can wait. Use fictional data throughout.

## Prepare each PC

Each developer needs their own checkout and Docker Desktop with Linux containers running. Use Windows PowerShell. Install a JDK 21 such as Temurin, Node.js with npm and Git. Node 26 was used for the latest drill. The repository includes Maven Wrapper. Docker supplies PostgreSQL and SeaweedFS. Chrome is needed for automated browser drills. Python 3.12 and uv are for engineering tools and optional local AI.

For a new developer, use a checkout that contains this guide and the launchers. Local commits are only available to other people after they receive that revision. Never transfer `.env`, secrets folders, model caches, database volumes or personal evidence between PCs.

Open the repository folder in VS Code and choose **Terminal → New Terminal**. Check the folder first. Every command here runs from the directory containing `portal.ps1`. If your checkout is elsewhere, change only the first line.

```powershell
Set-Location C:\Users\Varun\ChaosMind
Test-Path .\portal.ps1
java -version
node --version
npm.cmd --version
docker compose version
docker info --format '{{.OSType}}'
```

Expect True, Java 21, version numbers and linux. If Docker is unavailable, start Docker Desktop and wait until its engine is ready. The first build needs internet access for dependencies and container images. The core demo needs no cloud account or API key.

## Terminal 1 · Start the employee portal

```powershell
.\portal.ps1 -Build -Recovery
```

The launcher prepares ignored local settings, starts the primary database and object store, builds React, runs Maven verification, and starts Spring Boot. Leave the window running. Open [Nexus](http://127.0.0.1:18082/) after Spring reports startup. A long-running terminal is expected.

1. Open the ignored root `.env` file privately in your editor. Use username **employee** and the value beside `CM_EMPLOYEE_PASSWORD`. For the supervisor use **manager** and `CM_MANAGER_PASSWORD`. Copy only the value. Keep it out of screenshots, logs and chat.
2. Create a UTF-8 file called `leave-policy.txt` containing “Employees receive 18 days of annual leave.” Upload it as **Shared**. Upload a different fictional file as **Private**.
3. Verify both downloads. In a separate private browser window, sign in as manager. Only the shared file should appear there.

A clean checkout gets generated settings. Empty demo login entries are filled during startup. Existing storage passwords must continue to match their volumes. Keep `.env` and `secrets/leave.properties` on this PC. Recovery is optional. Omit `-Recovery` from both app launchers if you only need documents.

## Terminal 2 · Start shared backups

Open a second PowerShell terminal at the same repository root.

```powershell
.\continuity.ps1 -Build -Recovery
```

Open [Shared backups](http://127.0.0.1:18083/). Sign in again as employee. The backup uses its own login session. Wait for a successful catalog check and refresh. Select **Exact phrase in plain text**, enter **annual leave**, and download the cited revision. The private file should be absent. PostgreSQL stores the verified copy independently of the original object.

**After the first build**, use these commands in separate windows to reuse the JARs. Add `-Build` after a code change. Stop the old instance in its own window before restarting it.

```powershell
.\portal.ps1 -Recovery
```

```powershell
.\continuity.ps1 -Recovery
```

## Optional · Local document answers

Check Python and uv. On a new PC, the final command downloads and verifies two local models and their runtime. Run it only when you want this feature.

```powershell
uv --version
uv python find 3.12
.\ai\embeddings\setup.ps1 -Answers
```

Start or restart continuity. Select **Question about plain text** and ask “How many days of annual leave do employees receive?” A supported result quotes the source sentence with a download link. If the models are missing, the page still supports keyword search. A refusal means it could not verify an answer. Questions appear in local request URLs. Use fictional text.

## Terminals 3–5 · Engineering view

Keep both applications running. Use separate windows for the long-running servers below. The monitoring command starts Docker services in the background and returns.

**Terminal 3** starts the detector. Open [probe status](http://127.0.0.1:18085/api/status) and wait for samples.

```powershell
.\detector.ps1 -Build
```

**Terminal 4** starts metrics storage and Grafana, then runs the investigator with its separate history database.

```powershell
.\monitoring.ps1
.\investigator.ps1 -Port 18087
```

Open [Prometheus targets](http://127.0.0.1:19090/targets), [Grafana](http://127.0.0.1:13000/d/chaosmind/overview) and [investigator API](http://127.0.0.1:18087/docs). Grafana uses **admin** and the private file `infrastructure/monitoring/secrets/grafana_admin`. The standalone investigator defaults to 18086. Use **18087** for this walkthrough because the dashboard expects it.

**Terminal 5** runs the operations dashboard.

```powershell
.\dashboard.ps1 -Build
```

Open [Operations](http://127.0.0.1:18088/). A new PC may have no archived incidents. An empty [active list](http://127.0.0.1:18087/incidents) is normal when healthy. Compare it with [incident history](http://127.0.0.1:18087/incidents/history). A lab has its own detector and its finished reports are imported separately.

## Optional · Verify MCP and the investigator

Run these from a spare terminal. The MCP check needs the history API running on 18087. MCP uses a local process over standard input and output. There is no MCP browser page.

```powershell
.\investigator.ps1 -Test
.\investigator.ps1 -Evaluate
.\mcp.ps1 -Test
.\mcp.ps1 -Check -Port 18087
```

## Stop and resume safely

Use Ctrl+C in each foreground server window. Once those servers have stopped, these commands stop background services and preserve their data. Use only the lines for stacks you started.

```powershell
docker compose -f infrastructure/monitoring/compose.yaml stop
docker compose -f infrastructure/history/compose.yaml stop
docker compose --profile continuity stop
```

Rerun the launchers to resume. Do not remove volumes to resolve an authentication problem. The isolated lab handles its own cleanup.

## Fix common startup issues

| Symptom | What to check |
|---|---|
| PowerShell cannot find the script | Run `Get-Location` and `Test-Path .\portal.ps1`. Move to the repository root. |
| Script execution blocked | Check `Get-ExecutionPolicy -List`. Use an approved PowerShell configuration. Avoid changing machine-wide policy. |
| Port in use or WinError 10048 | Check the existing window and URL first. Reuse that instance or stop it with Ctrl+C. |
| Login fails | Use employee or manager with the matching local entry. Restart both apps after changing a login. Check for duplicate keys or empty credentials. |
| Database refuses a connection | Start the correct launcher. Check the host port and Docker health using the database guide. |
| No backup documents | Confirm Shared visibility, successful sync, eligible size and snapshot age. Retry a filename search without filters. |
| Leave stays queued | Start both apps with `-Recovery` from this checkout. Wait for readiness and a polling interval. Refresh the status before retrying. |
| No model answer | Try exact phrase search first. Verify UTF-8 plain text, local model setup and the availability of an unambiguous source sentence. |
| Maven cannot replace a JAR | Stop the previous application instance that owns the file. Rebuild from the repository root. |

To identify a listener without stopping it, replace the port with the one from the message.

```powershell
Get-NetTCPConnection -LocalPort 18087 -State Listen | Select-Object LocalPort,OwningProcess
```
