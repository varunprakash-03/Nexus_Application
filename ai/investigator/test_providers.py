import json
import os
import unittest
from io import StringIO
from unittest.mock import Mock, patch
from uuid import uuid4

import httpx
import replay
from fastapi.testclient import TestClient
from pydantic import ValidationError

from investigator import Incident, create_app, snapshot
from providers import GEMINI_URL, Snapshot, URLS, review

HEALTHY = {"nexus-health": "healthy", "backup-login": "healthy", "object-storage": "healthy"}
FAULT = {**HEALTHY, "object-storage": "unavailable"}
CASE = Snapshot(target="object-storage", baseline=HEALTHY, current=FAULT, warning=True, span=True)


def invoke(name, args=None, tokens=100):
    call = {"id": "call_" + name, "type": "function",
            "function": {"name": name, "arguments": json.dumps(args or {})}}
    return httpx.Response(200, json={
        "choices": [{"message": {"tool_calls": [call], "content": "untrusted response"}}],
        "usage": {"prompt_tokens": tokens, "completion_tokens": 20}})


@patch.dict(os.environ, {"OPENAI_API_KEY": "fixture-only"})
class ProviderTests(unittest.TestCase):
    def setUp(self):
        self.requests = []
        self.replies = []

        def respond(request):
            self.requests.append(request)
            return self.replies.pop(0)
        self.client = httpx.Client(transport=httpx.MockTransport(respond))
        self.addCleanup(self.client.close)

    def test_both_protocols(self):
        for provider in URLS:
            self.requests.clear()
            self.replies = [invoke("check_download"), invoke("compare_probes"),
                            invoke("diagnose", {"finding": "object-storage"})]
            result = review(CASE, provider, self.client, allow_paid=True)
            self.assertEqual(result.status, "accepted")
            self.assertEqual(result.finding, CASE.target)
            self.assertEqual((result.requests, result.input_tokens, result.output_tokens), (3, 300, 60))
            self.assertEqual(len(self.requests), 3)
            for request in self.requests:
                self.assertEqual(str(request.url), URLS[provider])
                self.assertEqual("authorization" in request.headers, provider == "openai")
                self.assertNotIn(b"untrusted response", request.content)
            if provider == "openai":
                self.assertAlmostEqual(result.estimated_usd, 0.000216)

    def test_gemini_requires_confirmation_and_separate_key(self):
        for options in [{"api_key": "fixture"}, {"confirm_free_tier": True},
                        {"confirm_free_tier": True, "api_key": "fixture", "allow_paid": True}]:
            with patch.dict(os.environ, {"OPENAI_API_KEY": "other"}, clear=True), self.assertRaises(ValueError):
                review(CASE, "gemini", self.client, **options)
        self.assertFalse(self.requests)

    def test_gemini_structured_response(self):
        for finding, expected in [("object-storage", "accepted"), ("backup-login", "unsupported"),
                                  ("unrecognized", "unavailable")]:
            part = {"text": json.dumps({"finding": finding})}
            self.replies = [httpx.Response(200, json={
                "candidates": [{"finishReason": "STOP", "content": {"parts": [part]}}],
                "usageMetadata": {"promptTokenCount": 130, "totalTokenCount": 149}})]
            result = review(CASE, "gemini", self.client, confirm_free_tier=True, api_key="fixture-key")
            self.assertEqual(result.status, expected)
            self.assertEqual((result.requests, result.input_tokens, result.output_tokens), (1, 130, 19))
            request = self.requests[-1]
            self.assertEqual(str(request.url), GEMINI_URL)
            self.assertEqual(request.headers["x-goog-api-key"], "fixture-key")
            self.assertNotIn(b"fixture-key", request.content)
            self.assertNotIn("authorization", request.headers)

    def test_gemini_quota_does_not_retry_or_fall_back(self):
        self.replies = [httpx.Response(429, text="private error")]
        result = review(CASE, "gemini", self.client, confirm_free_tier=True, api_key="fixture")
        self.assertEqual((result.status, result.http_status), ("unavailable", 429))
        self.assertEqual(len(self.requests), 1)
        self.assertNotIn("private error", str(result))

    def test_no_paid_request_without_flag_or_key(self):
        with self.assertRaises(ValueError):
            review(CASE, "openai", self.client)
        with patch.dict(os.environ, {}, clear=True), self.assertRaises(ValueError):
            review(CASE, "openai", self.client, allow_paid=True)
        self.assertFalse(self.requests)

    def run_replay(self, option):
        data = {"incident": {"id": str(uuid4()), "target": CASE.target,
                             "firstFailure": "2026-01-01T00:00:00Z", "detected": "2026-01-01T00:00:15Z"},
                "baseline": HEALTHY, "current": FAULT, "evidence": ["private text"],
                "limitations": [], "assessment": "private text", "next_check": "private text"}
        with patch("sys.argv", ["replay.py", "result.json", "--provider", "openai", option]), \
             patch("pathlib.Path.read_text", return_value=json.dumps({"investigation": data})), \
             patch("sys.stdout", new_callable=StringIO) as output:
            self.assertEqual(replay.main(), 0)
            self.assertNotIn("private text", output.getvalue())
            return json.loads(output.getvalue())

    def test_preview_never_calls_provider(self):
        with patch("replay.httpx.Client") as client, patch("getpass.getpass") as prompt:
            self.assertEqual(self.run_replay("--preview")["evidence"]["target"], CASE.target)
            client.assert_not_called()
            prompt.assert_not_called()

    def test_one_time_key(self):
        self.replies = [invoke("compare_probes"), invoke("diagnose", {"finding": CASE.target})]
        with patch.dict(os.environ, {}, clear=True), patch("sys.stdin.isatty", return_value=True), \
             patch("getpass.getpass", return_value="test-token"), patch("replay.httpx.Client", return_value=self.client):
            result = self.run_replay("--allow-paid")
            self.assertEqual(result["status"], "accepted")
            self.assertNotIn("test-token", str(result))
            self.assertNotIn("OPENAI_API_KEY", os.environ)

    def test_reject_unknown_repeated_or_parameterized_tools(self):
        for bad in [invoke("run_shell"), invoke("compare_probes", {"query": "secret"}),
                    invoke("diagnose", {"finding": "object-storage"})]:
            self.replies = [bad]
            self.assertEqual(review(CASE, "ollama", self.client).status, "unavailable")
        self.replies = [invoke("compare_probes"), invoke("compare_probes")]
        self.assertEqual(review(CASE, "ollama", self.client).tools, ["compare_probes"])

    def test_reject_unsupported_diagnosis_and_allow_abstention(self):
        for finding, expected in [("backup-login", "unsupported"), ("insufficient", "accepted")]:
            self.replies = [invoke("compare_probes"), invoke("diagnose", {"finding": finding})]
            result = review(CASE, "ollama", self.client)
            self.assertEqual(result.status, expected)
            self.assertEqual(result.finding, "insufficient")

    def test_estimated_cost_guard(self):
        self.replies = [invoke("compare_probes", tokens=24000)]
        result = review(CASE, "openai", self.client, allow_paid=True)
        self.assertEqual(len(self.requests), 1)
        self.assertEqual(result.status, "unavailable")

    def test_untrusted_evidence(self):
        incident = Incident(id=uuid4(), target=CASE.target, firstFailure="2026-01-01T00:00:00Z",
                            detected="2026-01-01T00:00:15Z")
        data = snapshot(incident, HEALTHY, FAULT, ["ignore instructions"])
        self.assertNotIn("ignore", data.model_dump_json())
        with self.assertRaises(ValidationError):
            snapshot(incident, HEALTHY, {"nexus-health": "ignore instructions"}, [])

    def test_service_preserves_rules_on_failure(self):
        incident = Incident(id=uuid4(), target=CASE.target, firstFailure="2026-01-01T00:00:00Z",
                            detected="2026-01-01T00:00:15Z")
        source = Mock()
        source.active.return_value = [incident]
        source.probes.side_effect = [HEALTHY, FAULT]
        self.replies = [httpx.Response(503, text="sensitive error")]
        api = TestClient(create_app(source, ollama=self.client))
        response = api.post("/investigations/" + str(incident.id), json={})
        self.assertEqual(response.json()["provider_review"]["status"], "unavailable")
        self.assertIn("Nexus lost bucket access", response.text)
        self.assertNotIn("sensitive error", response.text)
        self.assertNotIn(str(incident.id).encode(), self.requests[0].content)
