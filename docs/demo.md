# Present ChaosMind in ten minutes

**Opening pitch.** “I built a local resilience lab around a fictional employee portal. I wanted to see which work could continue when the main application stopped. Employees can retrieve verified shared files and save leave requests. Engineers can inspect incidents, and the recovery worker prevents duplicate leave submissions. I tested those claims in disposable Docker projects.”

## Before the presentation

Run the [Windows setup](start.md) in advance. Leave Nexus and backup running if you want a live product walkthrough. The automated drills use their own isolated containers and loopback ports. Do not stop the development services to demonstrate a failure.

From a spare PowerShell window at the repository root, prepare the lab and run two rehearsals. The first build and image downloads can take longer than a presentation slot.

```powershell
npm.cmd ci --prefix frontend/employee-portal
.\outage-lab.ps1 -Scenario Portfolio -Clients 4 -Build
.\outage-lab.ps1 -Scenario Recovery
```

Open only the evidence files, not your terminal history or credentials. Locate the two latest reports with this read-only command.

```powershell
foreach ($name in 'portfolio.json','recovery.json') {
    Get-ChildItem "frontend/employee-portal/test-results/cm-lab-*/$name" |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}
```

## Minutes 0–2 · The normal day

Open [Nexus](http://127.0.0.1:18082/). Show an employee's private and shared files. Use a second private browser window to show the manager can see only the shared one. Explain why permission to decide leave does not confer access to personal files. Open a previous revision to demonstrate version history.

## Minutes 2–4 · The continuity path

Open [Shared backups](http://127.0.0.1:18083/). Sign in separately. Point to the snapshot time. Search for **annual leave** and open the cited revision. If local models are installed, ask “How many days of annual leave do employees receive?” Explain that the displayed answer is a source sentence and the backend controls access.

If no answer is verified, show exact phrase search. This is a useful fallback demonstration. A successful snapshot is not proof of live data. Revocations may lag for up to 24 hours after the last check.

## Minutes 4–6 · Show an actual outage

Run the following in the rehearsal terminal. The script stops only its own Nexus container. The regular portal should stay available.

```powershell
.\outage-lab.ps1 -Scenario Portfolio -Clients 4
```

Show the current report's **checks**, **offlineBackup.verified** and **offlineBackup.p95Ms**. Four independent sessions use the same fictional account. Each runs 50 timed downloads per path. Explain that p95 is the elapsed time at or below which 95% of samples fell. The test leaves the databases and object store running.

## Minutes 6–8 · Recover an employee request

```powershell
.\outage-lab.ps1 -Scenario Recovery
```

Show the saved **queued.png** and **submitted.png** from this run's folder. The queue survived a backup process restart. The repeated operation returned the same leave ID. Check **managerVisibleRequests** equals one and **leaveStatus** is PENDING. This is delivery, not approval. The drill explicitly repeats the operation after commit. It does not physically drop a network reply.

## Minutes 8–10 · Explain the engineering tools

Show [Operations](http://127.0.0.1:18088/) if the engineering stack is running. Compare the active list with historical incidents. Recovery and Portfolio do not populate the incident archive. For a richer recording, prepare a Storage investigation before the demo.

```powershell
.\investigator.ps1 -Evaluate
```

On a new PC, the synthetic checks work with no archive. Tell the interviewer which results are synthetic and which came from actual lab runs. Close by explaining why multiple containers on one laptop still share a failure domain.

## Optional deeper demo · Trace one download

First build the regular continuity JAR with `.\continuity.ps1 -Build` in its own terminal. Install the employee portal dependencies as above. The next exercise requires Docker resources for the telemetry stack, Python 3.12, uv and the verified OpenTelemetry agent. The telemetry launcher downloads missing lab assets. Use this only on a PC where those downloads are approved.

```powershell
uv sync --locked --no-python-downloads --project ai/investigator
.\outage-lab.ps1 -Scenario Storage -Telemetry -Investigate -Build
```

Open the printed folder's **investigation.html**. Explain the difference between a storage warning, HTTP 503 span and the failing probe. Start the history-enabled investigator on 18087 and wait for archive import. Preview the MCP evidence paths without using a provider key.

```powershell
$report = Get-ChildItem frontend/employee-portal/test-results/cm-lab-*/investigation.html |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (!$report) { throw 'Run the storage investigation first.' }
$result = Join-Path $report.DirectoryName 'result.json'
.\investigator.ps1 -Replay $result -UseMcp -Port 18087 -Preview
```

The preview makes zero Gemini requests. If Wi-Fi is unavailable at interview time, present the earlier local reports and identify them as previous runs. Never fabricate a live outcome.
