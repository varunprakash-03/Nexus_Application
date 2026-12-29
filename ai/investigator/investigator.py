"""Local, read-only incident analysis. All telemetry queries are fixed here."""
from datetime import UTC, datetime, timedelta
from typing import Literal, TypedDict
from uuid import UUID

import httpx
from fastapi import FastAPI, HTTPException
from langgraph.graph import END, START, StateGraph
from langsmith import tracing_context
from pydantic import AwareDatetime, BaseModel, Field, TypeAdapter
from starlette.middleware.trustedhost import TrustedHostMiddleware

Target = Literal["object-storage", "nexus-health", "backup-login"]
STATES = {"0": "unknown", "1": "healthy", "2": "degraded", "3": "unavailable", "4": "recovering"}
PROBES = (
    'chaosmind_probe_state{job="incident-detector"} '
    'and on(job,instance,target) (time() - chaosmind_probe_last_timestamp_seconds < 20) '
    'and on(job,instance,target) (chaosmind_probe_last_timestamp_seconds > 0) '
    'and on(job,instance) (up{job="incident-detector"} == 1)'
)
ERRORS = (httpx.HTTPError, ValueError, KeyError, TypeError, IndexError, AttributeError)


class Incident(BaseModel):
    id: UUID
    target: Target
    firstFailure: AwareDatetime
    detected: AwareDatetime
    resolved: AwareDatetime | None = None


class Request(BaseModel, extra="forbid"):
    trace_id: str | None = Field(default=None, pattern=r"^[0-9a-f]{32}$")


class Report(BaseModel):
    incident: Incident
    model: Literal["mock"] = "mock"
    baseline: dict[Target, str]
    current: dict[Target, str]
    evidence: list[str]
    limitations: list[str]
    assessment: str
    next_check: str
    trace_id: str | None = None


class State(TypedDict, total=False):
    incident: Incident
    trace_id: str | None
    baseline: dict
    current: dict
    evidence: list[str]
    limitations: list[str]
    report: Report


class Sources:
    def __init__(self, client, detector="http://127.0.0.1:18085",
                 prometheus="http://127.0.0.1:19090", loki=None, tempo=None):
        self.client = client
        self.detector, self.prometheus = detector, prometheus
        self.loki, self.tempo = loki, tempo

    def read(self, url, **params):
        response = self.client.get(url, params=params, headers={"Accept": "application/json"})
        response.raise_for_status()
        return response.json()

    def active(self):
        try:
            items = TypeAdapter(list[Incident]).validate_python(
                self.read(self.detector + "/api/incidents"))
            return [i for i in items if i.resolved is None]
        except ERRORS:
            raise HTTPException(503, "Detector evidence unavailable") from None

    def probes(self, when):
        data = self.read(self.prometheus + "/api/v1/query", query=PROBES, time=when.timestamp())
        if data["status"] != "success":
            raise ValueError
        readings = {}
        for row in data["data"]["result"]:
            name = row["metric"]["target"]
            if name in readings or name not in ("object-storage", "nexus-health", "backup-login"):
                raise ValueError
            readings[name] = STATES[row["value"][1]]
        return readings

    def warning(self, incident, trace):
        query = f'{{service_name="nexus"}} |= "Document object read failed" | trace_id="{trace}"'
        now = datetime.now(UTC)
        # The request can fail one polling interval before the first failed probe.
        start = max(incident.firstFailure - timedelta(seconds=7), now - timedelta(minutes=10))
        data = self.read(self.loki + "/loki/api/v1/query_range", query=query, limit=1,
                         start=int(start.timestamp() * 1e9), end=int(now.timestamp() * 1e9))
        return data["status"] == "success" and any(r["values"] for r in data["data"]["result"])

    def failed_span(self, trace):
        data = self.read(self.tempo + "/api/traces/" + trace)
        for batch in data.get("batches", data.get("resourceSpans", [])):
            if not any(a["key"] == "service.name" and a["value"].get("stringValue") == "nexus"
                       for a in batch["resource"]["attributes"]):
                continue
            for scope in batch["scopeSpans"]:
                for span in scope["spans"]:
                    if any(a["key"] == "http.response.status_code" and
                           str(a["value"].get("intValue")) == "503" for a in span.get("attributes", [])):
                        return True
        return False


def workflow(source):
    def metrics(state):
        incident = state["incident"]
        result = {"limitations": [], "evidence": []}
        for key, when in [("baseline", incident.firstFailure - timedelta(seconds=1)),
                          ("current", datetime.now(UTC))]:
            try:
                result[key] = source.probes(when)
            except ERRORS:
                result[key] = {}
            if len(result[key]) < 3:
                result["limitations"].append(f"Incomplete {key} probe coverage.")
            if incident.target in result[key]:
                result["evidence"].append(f"Prometheus {key}: {incident.target} {result[key][incident.target]}")
        return result

    def correlate(state):
        evidence, gaps = list(state["evidence"]), list(state["limitations"])
        trace = state["trace_id"]
        try:
            if not source.loki or not source.tempo or not trace:
                gaps.append("No correlated log and trace supplied.")
            elif not source.warning(state["incident"], trace):
                gaps.append("No matching object read warning in the incident window.")
            else:
                evidence.append("Loki: Nexus reported a document object read failure.")
                if source.failed_span(trace):
                    evidence.append("Tempo: Nexus returned HTTP 503 in the same trace.")
                else:
                    gaps.append("No matching Nexus HTTP 503 span.")
        except ERRORS:
            gaps.append("Log or trace query unavailable.")
        return {"evidence": evidence, "limitations": gaps}

    def mock_model(state):
        target = state["incident"].target
        current = state["current"]
        assessment = "Insufficient evidence of an isolated ongoing failure."
        check = "Verify detector reachability, scrape freshness and dependencies."
        if (len(current) == 3 and current[target] == "unavailable"
                and state["baseline"].get(target) == "healthy"
                and all(v == "healthy" for k, v in current.items() if k != target)):
            assessment, check = {
                "object-storage": ("Nexus lost bucket access.", "Check storage reachability and bucket permissions."),
                "nexus-health": ("Nexus health checks failed.", "Inspect Nexus health and database connectivity."),
                "backup-login": ("Backup sign-in checks failed.", "Inspect continuity service availability."),
            }[target]
        return {"report": Report(**state, assessment=assessment, next_check=check)}

    graph = StateGraph(State)
    graph.add_sequence([metrics, correlate, mock_model])
    graph.add_edge(START, "metrics")
    graph.add_edge("mock_model", END)
    return graph.compile()


def create_app(source):
    api = FastAPI(title="ChaosMind investigations")
    api.add_middleware(TrustedHostMiddleware, allowed_hosts=["127.0.0.1", "localhost", "testserver"])
    graph = workflow(source)

    @api.get("/incidents")
    def active() -> list[Incident]:
        return source.active()

    @api.post("/investigations/{incident_id}")
    def investigate(incident_id: UUID, request: Request) -> Report:
        incident = next((i for i in source.active() if i.id == incident_id), None)
        if not incident:
            raise HTTPException(404, "Active incident not found")
        with tracing_context(enabled=False):
            return graph.invoke({"incident": incident, "trace_id": request.trace_id})["report"]

    return api


app = create_app(Sources(httpx.Client(timeout=4, trust_env=False)))
