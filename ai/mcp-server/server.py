"""Local MCP adapter for a trusted, fictional ChaosMind development stack."""
import argparse
import asyncio
import logging
from typing import Literal
from uuid import UUID

import httpx
from mcp import types
from mcp.server.lowlevel import Server
from mcp.server.stdio import stdio_server
from pydantic import AwareDatetime, BaseModel, Field, TypeAdapter

Target = Literal["object-storage", "nexus-health", "backup-login"]
Origin = Literal["lab", "development"]
Reading = Literal["unknown", "healthy", "degraded", "unavailable", "recovering"]
MAX_BYTES = 512 * 1024
log = logging.getLogger("chaosmind.mcp")


# Inputs use closed schemas. Only validated UUIDs can become path components.
class Empty(BaseModel, extra="forbid"):
    pass


class Page(Empty):
    limit: int = Field(default=10, strict=True, ge=1, le=25)
    offset: int = Field(default=0, strict=True, ge=0, le=100000)


class IncidentFilter(Page):
    origin: Origin | None = None
    target: Target | None = None


class ReportFilter(Page):
    incident_id: UUID | None = None


class IncidentKey(Empty):
    incident_id: UUID


class ReportKey(Empty):
    investigation_id: UUID


# Project only typed fields. In particular, drop prompts, free text and raw telemetry.
class Incident(BaseModel):
    id: UUID
    target: Target
    firstFailure: AwareDatetime
    detected: AwareDatetime
    resolved: AwareDatetime | None


class Archived(Incident):
    origin: Origin
    investigations: list[UUID] = Field(max_length=100)


class Evidence(BaseModel):
    target: Target
    baseline: dict[Target, Reading]
    current: dict[Target, Reading]
    warning: bool = Field(strict=True)
    span: bool = Field(strict=True)


class Verdict(BaseModel):
    provider: Literal["gemini", "openai", "ollama"]
    status: Literal["accepted", "unsupported", "unavailable"]
    finding: Target | Literal["insufficient"]


class Review(BaseModel):
    provenance: Literal["live", "replay", "operator"]
    result: Verdict


class Summary(BaseModel):
    id: UUID
    incident_id: UUID
    origin: Origin
    detected: AwareDatetime
    resolved: AwareDatetime | None
    saved_at: AwareDatetime


class Report(Summary):
    evidence: Evidence
    assessment: Literal["Nexus lost bucket access.", "Nexus health checks failed.",
                        "Backup sign-in checks failed.", "Insufficient evidence of an isolated ongoing failure."]
    reviews: list[Review] = Field(max_length=100)


TOOLS = {
    "get_active_incidents": (Empty, "List open development incidents only. An empty list says nothing about history."),
    "get_incident_history": (IncidentFilter, "Page through archived incidents. Use origin lab for outage exercises."),
    "get_incident_details": (IncidentKey, "Read an archived incident and its linked investigation IDs."),
    "get_investigation_history": (ReportFilter, "List saved investigation summaries, optionally for one incident."),
    "get_investigation_report": (ReportKey, "Read saved evidence, rule assessment and separate provider reviews."),
    "compare_baseline": (ReportKey, "Compare pre-failure and investigation-time probe readings. Missing means unobserved."),
}


def compare(report):
    readings = report.evidence
    changes = {}
    for target in ("nexus-health", "object-storage", "backup-login"):
        before = readings.baseline.get(target)
        during = readings.current.get(target)
        changes[target] = {"baseline": before, "during": during,
                           "changed": None if None in (before, during) else before != during}
    return {"investigation_id": str(report.id), "incident_id": str(report.incident_id),
            "origin": report.origin, "readings": changes}


class Gateway:
    def __init__(self, port, transport=None):
        if port not in (18086, 18087):
            raise ValueError("Unsupported investigator port")
        self.base = f"http://127.0.0.1:{port}"
        self.transport = transport

    async def get(self, path, schema, params=None):
        async with asyncio.timeout(8), httpx.AsyncClient(
            base_url=self.base, transport=self.transport, follow_redirects=False, trust_env=False, timeout=5
        ) as client:
            async with client.stream("GET", path, params=params, headers={"Accept-Encoding": "identity"}) as r:
                r.raise_for_status()
                if (r.headers.get("content-type", "").split(";")[0] != "application/json"
                        or r.headers.get("content-encoding", "identity") != "identity"):
                    raise ValueError
                body = bytearray()
                async for chunk in r.aiter_bytes(chunk_size=16384):
                    if len(body) + len(chunk) > MAX_BYTES:
                        raise ValueError
                    body.extend(chunk)
        return TypeAdapter(schema).validate_json(body, strict=True)

    async def invoke(self, name, arguments):
        values = TOOLS[name][0].model_validate(arguments).model_dump(mode="json", exclude_none=True)
        if name == "get_active_incidents":
            events = await self.get("/incidents", list[Incident])
            if len(events) > 3 or any(event.resolved for event in events):
                raise ValueError
            return {"incidents": [event.model_dump(mode="json") for event in events]}
        if name in ("get_incident_history", "get_investigation_history"):
            key, schema = ("incidents", list[Archived]) if name == "get_incident_history" else (
                "investigations", list[Summary])
            rows = await self.get(f"/{key}/history", schema, values)
            if len(rows) > values["limit"]:
                raise ValueError
            return {key: [row.model_dump(mode="json") for row in rows]}
        if name == "get_incident_details":
            item = await self.get("/incidents/" + values["incident_id"], Archived)
            if str(item.id) != values["incident_id"]:
                raise ValueError
            return item.model_dump(mode="json")
        report = await self.get("/investigations/" + values["investigation_id"], Report)
        if str(report.id) != values["investigation_id"]:
            raise ValueError
        return compare(report) if name == "compare_baseline" else report.model_dump(mode="json")


def error(message):
    return types.CallToolResult(isError=True, content=[types.TextContent(type="text", text=message)])


def make_server(gateway):
    server = Server("chaosmind")

    @server.list_tools()
    async def tools():
        return [types.Tool(name=name, description=description, inputSchema=model.model_json_schema(),
                           annotations=types.ToolAnnotations(readOnlyHint=True, destructiveHint=False,
                                                             idempotentHint=True, openWorldHint=False))
                for name, (model, description) in TOOLS.items()]

    # Validate inside the handler so validation errors cannot echo arbitrary argument values.
    @server.call_tool(validate_input=False)
    async def call(name, arguments):
        if name not in TOOLS:
            log.info("tool=unknown outcome=error")
            return error("Unknown tool.")
        try:
            result = await gateway.invoke(name, arguments)
        except httpx.HTTPStatusError as exc:
            result = error("Record or history route missing." if exc.response.status_code == 404
                           else "Investigator API refused or failed the request.")
        except (httpx.HTTPError, TimeoutError):
            result = error("Investigator unavailable. Check the local server and port.")
        except (ValueError, TypeError, KeyError):
            result = error("Invalid tool arguments or unexpected investigator response.")
        log.info("tool=%s outcome=%s", name, "ok" if isinstance(result, dict) else "error")
        return result

    return server


async def run(port):
    server = make_server(Gateway(port))
    async with stdio_server() as (reader, writer):
        await server.run(reader, writer, server.create_initialization_options())


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, choices=(18086, 18087), default=18086)
    logging.basicConfig(level=logging.INFO)
    logging.getLogger("httpx").setLevel(logging.WARNING)
    # The SDK's unknown-tool warning otherwise repeats a caller-controlled name.
    logging.getLogger("mcp").setLevel(logging.ERROR)
    asyncio.run(run(parser.parse_args().port))
