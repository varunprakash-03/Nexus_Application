"""One model-selected archive read and one independent structured diagnosis."""
import asyncio
from pathlib import Path
import sys
from uuid import UUID, uuid5

import httpx
from mcp import ClientSession, StdioServerParameters
from mcp.client.stdio import stdio_client

from providers import MODELS, OUTPUT_LIMIT, Review, Snapshot, gemini_request, gemini_review

SERVER = Path(__file__).resolve().parents[1] / "mcp-server/server.py"
TOOLS = {
    "compare_baseline": "Compare the three probes before and during an incident.",
    "get_investigation_report": "Read probe comparisons plus correlated document download evidence.",
}


def choose(client, key, report, target):
    prompt = ("Choose exactly one evidence tool for the selected incident. Prefer the report for "
              "storage incidents involving downloads and the baseline for other probes. Target: " + target)
    body = {
        "contents": [{"role": "user", "parts": [{"text": prompt}]}],
        "tools": [{"functionDeclarations": [
            {"name": name, "description": description} for name, description in TOOLS.items()]}],
        "toolConfig": {"functionCallingConfig": {"mode": "ANY"}},
        "generationConfig": {"maxOutputTokens": OUTPUT_LIMIT},
    }
    call = gemini_request(client, key, report, body)["functionCall"]
    if call["name"] not in TOOLS or call.get("args", {}) != {}:
        raise ValueError("Unapproved tool request")
    return call["name"]


async def read(session, name, **args):
    result = await session.call_tool(name, args)
    if result.isError or not isinstance(result.structuredContent, dict):
        raise ValueError("MCP read failed")
    return result.structuredContent


async def evidence_for(session, name, investigation_id, incident_id, expected):
    data = await read(session, name, investigation_id=investigation_id)
    if data["origin"] != "lab" or data["incident_id"] != incident_id:
        raise ValueError("Wrong incident")
    if name == "compare_baseline":
        if data["investigation_id"] != investigation_id:
            raise ValueError("Wrong comparison")
        readings = data["readings"]
        fields = {field: {k: v[field] for k, v in readings.items() if v[field] is not None}
                  for field in ("baseline", "during")}
        actual = Snapshot(target=expected.target, baseline=fields["baseline"], current=fields["during"],
                          warning=False, span=False)
        if actual.baseline != expected.baseline or actual.current != expected.current:
            raise ValueError("Probe mismatch")
    else:
        actual = Snapshot.model_validate(data["evidence"], strict=True)
        if data["id"] != investigation_id or actual != expected:
            raise ValueError("Report mismatch")
    return actual


async def investigate(session, project, incident_id, expected, client, key, report):
    investigation_id = str(uuid5(project, incident_id))
    # Check the operator's selection and the local service before consuming quota.
    details = await read(session, "get_incident_details", incident_id=incident_id)
    if (details["origin"] != "lab" or details["id"] != incident_id
            or details["target"] != expected.target or investigation_id not in details["investigations"]):
        raise ValueError("Missing lab report")
    tools = (await session.list_tools()).tools
    safe = {t.name for t in tools if t.annotations and t.annotations.readOnlyHint is True}
    if not set(TOOLS).issubset(safe):
        raise ValueError("Required read tools unavailable")
    if client is None:
        for name in TOOLS:
            await evidence_for(session, name, investigation_id, incident_id, expected)
        return
    name = await asyncio.to_thread(choose, client, key, report, expected.target)
    actual = await evidence_for(session, name, investigation_id, incident_id, expected)
    report.tools.append(name)
    await asyncio.to_thread(gemini_review, actual, client, key, report)


async def run_mcp(project, incident_id, evidence, port, *, client=None, key=None, confirmed=False):
    if port not in (18086, 18087) or (client is not None and (not confirmed or not key)):
        raise ValueError("Invalid MCP mode or missing Free Tier confirmation")
    params = StdioServerParameters(command=sys.executable, args=[str(SERVER), "--port", str(port)])
    report = Review(provider="gemini", model=MODELS["gemini"])
    try:
        async with stdio_client(params) as (reader, writer), ClientSession(reader, writer) as session:
            await session.initialize()
            await investigate(session, UUID(str(project)), str(incident_id), evidence, client, key, report)
    except (ExceptionGroup, OSError, ValueError, httpx.HTTPError, KeyError, TypeError, AttributeError):
        # Errors can include upstream content. Never print them or retry.
        if client is None:
            raise ValueError("Check the history API port and selected lab report.") from None
    return report
