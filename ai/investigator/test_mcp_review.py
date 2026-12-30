import json
import unittest
from types import SimpleNamespace
from unittest.mock import AsyncMock
from uuid import uuid4, uuid5

import httpx

from mcp_review import TOOLS, investigate, run_mcp
from providers import GEMINI_URL, MODELS, Review
from test_providers import CASE


def reply(part):
    return httpx.Response(200, json={"usageMetadata": {"promptTokenCount": 20, "totalTokenCount": 30},
        "candidates": [{"finishReason": "STOP", "content": {"parts": [part]}}]})


def selected(name, **args):
    return reply({"functionCall": {"name": name, "args": args}})


class SelectionTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.project, self.incident = uuid4(), str(uuid4())
        self.report_id = str(uuid5(self.project, self.incident))
        self.requests = []
        self.responses = []
        self.tools = []
        self.evidence = CASE.model_dump()

        def respond(request):
            self.requests.append(request)
            return self.responses.pop(0)

        self.client = httpx.Client(transport=httpx.MockTransport(respond))
        self.addCleanup(self.client.close)
        self.session = AsyncMock()
        self.session.list_tools.return_value = SimpleNamespace(tools=[
            SimpleNamespace(name=name, annotations=SimpleNamespace(readOnlyHint=True)) for name in TOOLS])
        self.session.call_tool.side_effect = self.lookup
        self.report = Review(model=MODELS["gemini"], provider="gemini")

    def lookup(self, name, args):
        self.tools.append(name)
        data = {"origin": "lab", "incident_id": self.incident, "assessment": "private-marker"}
        if name == "get_incident_details":
            self.assertEqual(args, {"incident_id": self.incident})
            data.update(id=self.incident, target=CASE.target, investigations=[self.report_id])
        else:
            self.assertEqual(args, {"investigation_id": self.report_id})
            if name == "get_investigation_report":
                data.update(id=self.report_id, evidence=self.evidence)
            else:
                data.update(investigation_id=self.report_id, readings={
                    k: {"baseline": v, "during": CASE.current[k]} for k, v in CASE.baseline.items()})
        return SimpleNamespace(isError=False, structuredContent=data)

    async def execute(self):
        await investigate(self.session, self.project, self.incident, CASE, self.client, "test-only", self.report)

    async def check_selection(self, name):
        self.responses = [selected(name), reply({"text": '{"finding":"object-storage"}'})]
        await self.execute()
        self.assertEqual(self.report.status, "accepted")
        self.assertEqual(self.report.tools, [name])
        self.assertEqual(self.tools, ["get_incident_details", name])
        self.assertEqual((self.report.requests, self.report.input_tokens, self.report.output_tokens), (2, 40, 20))
        for request in self.requests:
            self.assertEqual(str(request.url), GEMINI_URL)
            for marker in [self.incident, self.report_id, "private-marker", "test-only"]:
                self.assertNotIn(marker.encode(), request.content)
        sent = json.loads(self.requests[-1].content)["contents"][0]["parts"][0]["text"]
        self.assertEqual('"warning":' in sent, name == "get_investigation_report")

    async def test_compare(self):
        await self.check_selection("compare_baseline")

    async def test_report(self):
        await self.check_selection("get_investigation_report")

    async def test_confirmation_required(self):
        with self.assertRaises(ValueError):
            await run_mcp(self.project, self.incident, CASE, 18087, client=self.client, key="fixture")
        self.assertFalse(self.requests)

    async def test_quota_error(self):
        self.responses = [httpx.Response(429)]
        with self.assertRaises(httpx.HTTPStatusError):
            await self.execute()
        self.assertEqual(len(self.requests), 1)
        self.assertEqual(self.report.http_status, 429)
        self.assertEqual(self.tools, ["get_incident_details"])

    async def test_no_cross_incident_requests(self):
        for bad in [selected("get_active_incidents"), selected("compare_baseline", investigation_id=str(uuid4()))]:
            self.responses = [bad]
            with self.assertRaises(ValueError):
                await self.execute()
        self.assertEqual(self.tools, ["get_incident_details"] * 2)
        self.assertEqual(len(self.requests), 2)

    async def test_refuse_unmatched_evidence(self):
        self.evidence["span"] = False
        self.responses = [selected("get_investigation_report")]
        with self.assertRaises(ValueError):
            await self.execute()
        self.assertEqual(len(self.requests), 1)
