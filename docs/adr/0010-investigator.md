# 0010 · Start investigations with a deterministic baseline

## Scope

Use a Python 3.12 FastAPI service for local engineering experiments. Keep the employee portal and Java CI independent. The API has no user accounts and must remain on loopback in a trusted fictional environment. The PowerShell launcher disables forwarded headers. No production data or external model access is authorized.

The operator chooses an active detector incident by UUID. Only the detector supplies the target and event times. The optional trace ID must be 32 lowercase hexadecimal characters. The API accepts no user-supplied queries, hosts, prompts, credentials or remediation commands. A detector error yields HTTP 503 and an unknown or resolved incident yields 404.

## Workflow

LangGraph executes a fixed sequence with no model-driven loops. At most five upstream reads occur per investigation.

1. Fetch active incidents. Query Prometheus one second before the first failed observation and again at investigation time. Use recent probe readings from a successful scrape. This is a point comparison, not a statistical baseline. A missing sample stays missing.
2. In the isolated telemetry exercise only, query Loki for the supplied trace ID and a fixed object-read warning. Include seven seconds before the first failure to cover probe delay and bound the search to the last ten minutes. Fetch the corresponding Tempo trace only after finding that warning. Look for a Nexus span reporting HTTP 503. The trace is a supporting observation. A caller can supply a trace ID, so correlation alone cannot prove causation.
3. A deterministic mock emits an isolated-failure assessment only when the target changed from healthy to unavailable and both other probes are healthy. Otherwise it reports insufficient evidence. Recommendations are static and require human review. The application never runs remediation.

The optional test runs FastAPI in process against the ephemeral stack with a generated Grafana session passed over stdin. Only the lab Grafana proxy receives the session header. The lab runner controls fault injection separately. The saved report includes normalized readings, event IDs and fixed observations. It excludes raw logs, request bodies, session material and exception text. Keep the report folder local.

## Next evaluation

Before adding hosted inference, decide on a provider, cost limit and data policy. Compare model output to the mock against held-out incidents, including ambiguous failures and missing probes. Test unsupported claims and abstentions as well as accuracy and cost.

## Interview practice

- Why can a 503 span and missing bucket access still leave the root cause uncertain?
- How would you prevent a model from turning a log message into an instruction?
- What bias arises from evaluating only the scenario used to design the rules?
