import unittest
from unittest.mock import Mock
from uuid import uuid4

import httpx
from fastapi.testclient import TestClient

from investigator import Incident, Sources, create_app

HEALTHY = {"object-storage": "healthy", "backup-login": "healthy", "nexus-health": "healthy"}
TRACE = "a" * 32


class InvestigationTests(unittest.TestCase):
    def setUp(self):
        self.event = Incident(id=uuid4(), target="object-storage",
                              firstFailure="2026-01-02T10:00:00Z", detected="2026-01-02T10:00:12Z")
        self.source = Mock()
        self.source.active.return_value = [self.event]
        self.source.probes.side_effect = [HEALTHY, dict(HEALTHY, **{"object-storage": "unavailable"})]
        self.api = TestClient(create_app(self.source))
        self.path = "/investigations/" + str(self.event.id)

    def test_correlated(self):
        report = self.api.post(self.path, json={"trace_id": TRACE}).json()
        self.assertEqual(report["assessment"], "Nexus lost bucket access.")
        self.assertEqual(len(report["evidence"]), 4)
        self.assertEqual(report["limitations"], [])
        self.assertEqual(report["model"], "mock")

    def test_missing_or_conflicting_evidence(self):
        for readings in [({}, {}), (HEALTHY, HEALTHY), (HEALTHY, httpx.ReadTimeout("secret")),
                         (HEALTHY, {key: "unavailable" for key in HEALTHY})]:
            self.source.probes.side_effect = readings
            report = self.api.post(self.path, json={}).json()
            self.assertIn("Insufficient", report["assessment"])
            self.assertNotIn("secret", str(report))
        self.source.warning.assert_not_called()

    def test_no_matching_log_skips_trace(self):
        self.source.warning.return_value = False
        report = self.api.post(self.path, json={"trace_id": TRACE}).json()
        self.assertTrue(report["limitations"])
        self.source.failed_span.assert_not_called()

    def test_reject_untrusted_parameters(self):
        for payload in [{"trace_id": "../admin"}, {"url": "http://example.org"}, {"query": "up"}]:
            self.assertEqual(self.api.post(self.path, json=payload).status_code, 422)
        self.source.active.assert_not_called()

    def test_unknown_incident(self):
        self.source.active.return_value = []
        self.assertEqual(self.api.post(self.path, json={}).status_code, 404)
        self.source.probes.assert_not_called()

    def test_detector_failure(self):
        def respond(request):
            return httpx.Response(503, text="secret")
        with httpx.Client(transport=httpx.MockTransport(respond)) as client:
            response = TestClient(create_app(Sources(client))).get("/incidents")
        self.assertEqual(response.status_code, 503)
        self.assertNotIn("secret", response.text)
