"""End-to-end protocol check against a running history-enabled investigator."""
import argparse
import asyncio
from pathlib import Path
import sys

from mcp import ClientSession, StdioServerParameters
from mcp.client.stdio import stdio_client


async def verify(port):
    params = StdioServerParameters(command=sys.executable,
        args=[str(Path(__file__).with_name("server.py")), "--port", str(port)])
    async with stdio_client(params) as (reader, writer), ClientSession(reader, writer) as session:
        await session.initialize()
        tools = (await session.list_tools()).tools
        assert {t.name for t in tools} == {
            "list_applications", "get_active_incidents", "get_incident_history", "get_incident_details",
            "get_investigation_history", "get_investigation_report", "compare_baseline"}
        assert all(t.annotations.readOnlyHint and not t.annotations.destructiveHint for t in tools)

        async def call(name, **args):
            result = await session.call_tool(name, args)
            if result.isError:
                raise RuntimeError(name + ": " + result.content[0].text)
            return result.structuredContent

        apps = await call("list_applications")
        assert any(row["application"] == "nexus" for row in apps["applications"])
        active = await call("get_active_incidents")
        history = await call("get_incident_history", origin="lab", limit=25)
        summaries = await call("get_investigation_history", limit=25)
        print("Active:", len(active["incidents"]), "Lab page:", len(history["incidents"]),
              "Report page:", len(summaries["investigations"]))
        if not summaries["investigations"]:
            raise RuntimeError("Run a storage investigation to supply the report fixture.")
        item = summaries["investigations"][0]
        incident = await call("get_incident_details", incident_id=item["incident_id"])
        assert item["id"] in incident["investigations"]
        report = await call("get_investigation_report", investigation_id=item["id"])
        comparison = await call("compare_baseline", investigation_id=item["id"])
        assert comparison["incident_id"] == report["incident_id"] == incident["id"]
        for target, row in comparison["readings"].items():
            assert row["during"] == report["evidence"]["current"].get(target)
            assert row["baseline"] == report["evidence"]["baseline"].get(target)
        for name, args in [("get_incident_history", {"limit": 1000}),
                           ("get_active_incidents", {"url": "private-marker"}),
                           ("get_incident_details", {"incident_id": "private-marker"}),
                           ("start_investigation", {})]:
            result = await session.call_tool(name, args)
            assert result.isError and "private-marker" not in str(result.content)
        print("Seven read tools verified. Four disallowed calls rejected.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, choices=(18086, 18087), default=18086)
    asyncio.run(asyncio.wait_for(verify(parser.parse_args().port), timeout=45))
