# ChaosMind

Nexus is a fictional employee portal. ChaosMind uses it to test three questions. Can employees retrieve an authorized document during a failure? Can an interrupted leave submission be delivered once? Can engineers distinguish a missing signal from an unavailable dependency?

## Employee and recovery paths

```mermaid
flowchart LR
  User[Employee] -->|Portal session| Nexus[React / Spring Boot]
  Nexus -->|Profiles, revisions, leave| Primary[(Primary PostgreSQL)]
  Nexus -->|Original bytes| Objects[(SeaweedFS)]
  User -->|Separate sign-in| Backup[Continuity service]
  Sync[Snapshot worker] -->|Shared metadata| Primary
  Sync -->|Selected bytes| Objects
  Sync -->|Verified snapshot| Replica[(Backup PostgreSQL)]
  Backup -->|Read copies and queue requests| Replica
  Backup -->|Optional local inference| Models[MiniLM and FLAN-T5]
  Worker[Delivery worker] -->|Claim and record outcome| Replica
  Worker -->|Opt-in keyed submission| Nexus
```

The snapshot and delivery workers run inside the continuity process. A 20 MiB selection budget limits copied bytes. The [snapshot policy](adr/0005-continuity.md) excludes private files before ranking. A failed catalog scan preserves the previous snapshot for up to 24 hours after the last successful check. That availability window also delays revocation. Download checks verify the requested revision and checksum.

The [local answer path](adr/0020-local-answers.md) quotes a source sentence after verifying the model's proposal. The application constructs citations. Employees can still search and download files if the models are unavailable.

## What happens after a lost acknowledgement?

```mermaid
sequenceDiagram
  participant E as Employee
  participant B as Continuity
  participant Q as Backup PostgreSQL
  participant N as Nexus
  participant P as Primary PostgreSQL
  E->>B: Submit leave with request ID
  B->>Q: Commit request and queue event
  B-->>E: Accepted for delivery
  B->>N: Check readiness
  N-->>B: Ready
  B->>N: Submit with same ID
  N->>P: Lock employee, validate and commit
  N--xB: Acknowledgement lost
  B->>Q: Record uncertain result and next attempt
  B->>N: Retry same ID and payload
  N->>P: Look up committed leave
  N-->>B: Original leave ID
  B->>Q: Record submitted status
```

This diagram describes the intended retry path. The [recovery drill](adr/0022-recovery-drill.md) explicitly repeats a committed submission. The queue tests separately simulate an uncertain response. Approval remains a manager action.

## Engineering and investigation paths

```mermaid
flowchart LR
  Detector[Incident detector] -->|Probe| Nexus[Nexus and storage health]
  Detector -->|Probe| Login[Backup sign-in]
  Prom[Prometheus] -->|Scrape| Detector
  Nexus -->|Optional lab telemetry| Logs[Loki and Tempo]
  Grafana --> Prom
  Grafana --> Logs
  Agent[FastAPI / LangGraph] -->|Fixed reads| Detector
  Agent --> Prom
  Agent --> Logs
  Agent --> History[(Investigation history)]
  Dashboard[Operations dashboard] --> Agent
  Dashboard --> Detector
  MCP[Local stdio MCP] -->|Allowlisted reads| Agent
  Operator[Operator replay] --> MCP
  Operator -->|Optional normalized evidence| Gemini
```

The investigator compares baseline and current probes. Correlated warnings and traces support a finding. They cannot establish a root cause on their own. Active incidents disappear after recovery. The [separate archive](adr/0012-investigation-history.md) retains history. [MCP](adr/0013-mcp.md) exposes local read-only tools. [Gemini replay](adr/0014-gemini-mcp.md) is operator initiated and limited to confirmed Free Tier fictional evidence.

All services share one development host. Local process isolation cannot demonstrate resilience to host or region failure. The engineering tools assume a trusted workstation. See [the evaluation](portfolio.md) for observed results and remaining work.
