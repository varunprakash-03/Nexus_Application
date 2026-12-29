"""Exercise real PostgreSQL with session-local tables and synthetic events only."""
from contextlib import contextmanager
import asyncio
from datetime import UTC, datetime, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Thread
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock, patch
from uuid import uuid4

from fastapi import HTTPException
from fastapi.testclient import TestClient

from history import DDL, History, connect, save_event
from investigator import Incident, create_app
from providers import Review
from replay import archive_review
import applications


class HistoryTests(unittest.TestCase):
    def setUp(self):
        self.db = connect()
        self.addCleanup(self.db.close)
        self.db.execute("SET search_path TO pg_temp")
        self.db.execute(DDL.replace("CREATE TABLE", "CREATE TEMP TABLE"))
        self.db.commit()

        @contextmanager
        def connection():
            with self.db.transaction():
                yield self.db

        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name).resolve()
        self.source = Mock()
        self.source.events.return_value = []
        self.source.active.return_value = []
        self.event = Incident(id=uuid4(), target="object-storage",
                              firstFailure="2026-01-02T10:00:00Z", detected="2026-01-02T10:00:12Z")
        self.resolved = dict(self.event.model_dump(mode="json"), resolved="2026-01-02T10:01:00Z")
        self.history = History(self.source, self.root, connection)
        self.client = TestClient(create_app(self.source, history=self.history))

    def fixture(self):
        folder = self.root / ("cm-lab-" + str(uuid4()))
        folder.mkdir()
        healthy = {"object-storage": "healthy", "nexus-health": "healthy", "backup-login": "healthy"}
        self.source.probes.side_effect = [healthy, {**healthy, "object-storage": "unavailable"}]
        report = {"incident": self.event.model_dump(mode="json"), "baseline": healthy,
                  "current": {**healthy, "object-storage": "unavailable"}, "assessment": "untrusted",
                  "evidence": ["untrusted"], "limitations": [], "next_check": "untrusted"}
        path = folder / "result.json"
        path.write_text(json.dumps({"project": folder.name, "incidents": [self.resolved],
                                    "investigation": report}), encoding="utf-8")
        return path

    def test_import_restart_and_review(self):
        path = self.fixture()
        self.history.refresh()
        receipt = Review(provider="gemini", model="gemini-3.1-flash-lite",
                         finding="object-storage", status="accepted", tools=["compare_baseline"])
        with patch("replay.LAB", self.root):
            archive_review(path, self.event.id, receipt)
        with self.client as api:
            self.assertEqual(api.get("/incidents").json(), [])
            events = api.get("/incidents/history?origin=lab&target=object-storage").json()
            self.assertEqual(len(events), 1)
            report_id, = events[0]["investigations"]
            self.assertEqual(api.get("/incidents/history?origin=development").json(), [])
            self.assertEqual(api.get("/incidents/history?offset=1").json(), [])
            self.assertEqual(api.get("/incidents/history?limit=0").status_code, 422)
            self.assertEqual(api.get("/incidents/" + str(self.event.id)).json(), events[0])
            self.assertEqual(api.get("/investigations/" + str(uuid4())).status_code, 404)
        another = History(self.source, self.root, self.history.connect)
        with TestClient(create_app(self.source, history=another)) as api:
            reports = api.get("/investigations/history?incident_id=" + str(self.event.id))
            self.assertNotIn("untrusted", reports.text)
            report, = reports.json()
            self.assertEqual(report, api.get("/investigations/" + report_id).json())
            review, = report["reviews"]
            self.assertEqual(review["provenance"], "replay")
            self.assertEqual(review["result"]["tools"], ["compare_baseline"])
            self.assertEqual(report["assessment"], "Nexus lost bucket access.")

    def test_resolution_is_monotonic(self):
        self.source.active.return_value = [self.event]
        self.source.events.return_value = [self.event]
        self.source.probes.return_value = {}
        with self.client as api:
            report = api.post("/investigations/" + str(self.event.id), json={}).json()
            self.source.events.return_value = [Incident.model_validate(self.resolved)]
            self.history.refresh()
            with self.history.connect() as db:
                save_event(db, self.event)
            self.source.events.side_effect = HTTPException(503)
            self.history.refresh()
            saved = api.get("/investigations/" + report["investigation_id"]).json()
            self.assertEqual(saved["resolved"], self.resolved["resolved"])
            self.assertEqual(saved["origin"], "development")

    def test_invalid_import_rolls_back(self):
        path = self.fixture()
        raw = json.loads(path.read_text())
        raw["investigation"]["incident"]["id"] = str(uuid4())
        path.write_text(json.dumps(raw))
        with self.assertLogs("uvicorn.error", level="WARNING"):
            self.history.refresh()
        self.assertEqual(self.history.incidents(), [])

    def test_http_application_lifecycle_and_scope(self):
        class FictionalOrders(BaseHTTPRequestHandler):
            status = 200

            def do_GET(self):
                self.send_response(self.status if self.path == "/ready" else 404)
                self.end_headers()

            def log_message(self, *args):
                pass

        server = ThreadingHTTPServer(("127.0.0.1", 0), FictionalOrders)
        self.addCleanup(server.server_close)
        Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.shutdown)
        app = applications.Endpoint(name="orders", port=server.server_port, path="/ready")
        with self.history.connect() as db:
            applications.register(db, app)
            save_event(db, self.event)
        with self.assertRaises(ValueError), self.history.connect() as db:
            applications.register(db, app)
        now = datetime.now(UTC) - timedelta(seconds=45)

        def sample(status):
            nonlocal now
            now += timedelta(seconds=5)
            FictionalOrders.status = status
            observed = asyncio.run(applications.probe(app))
            with self.history.connect() as db:
                applications.observe(db, app, observed, now)

        for status in (200, 503, 503):
            sample(status)
        self.assertEqual(self.client.get("/incidents?application=orders").json(), [])
        sample(503)
        sample(503)
        incident, = self.client.get("/incidents?application=orders").json()
        self.assertEqual(incident["target"], "http-health")
        self.assertEqual(self.client.get("/incidents/" + incident["id"]).status_code, 404)
        self.assertEqual(self.client.get(f"/incidents/{self.event.id}?application=orders").status_code, 404)
        self.assertEqual(self.client.get("/incidents/history?application=missing").status_code, 404)
        self.assertEqual(self.client.get("/incidents/history").json()[0]["id"], str(self.event.id))
        report, = self.client.get("/investigations/history?application=orders").json()
        self.assertEqual(report["evidence"]["baseline"], {"http-health": "healthy"})
        self.assertEqual(self.client.get("/investigations/" + report["id"]).status_code, 404)
        self.assertEqual(self.client.get("/investigations/history").json(), [])
        for status in (200, 200, 302, 200, 200):
            sample(status)
        self.assertEqual(len(self.client.get("/incidents?application=orders").json()), 1)
        sample(200)
        self.assertEqual(self.client.get("/incidents?application=orders").json(), [])
        resolved, = self.client.get("/incidents/history?application=orders").json()
        self.assertEqual(incident["id"], resolved["id"])
        self.assertTrue(resolved["resolved"])
        with self.history.connect() as db:
            applications.enable(db, "orders", False)
        self.assertFalse(applications.endpoints(self.history.connect))
        self.assertEqual(self.client.get("/applications").json()[1]["state"], "paused")
        with self.history.connect() as db:
            applications.enable(db, "orders", True)
        asyncio.run(applications.sample(self.history.connect))
        status = self.client.get("/applications").json()[1]
        self.assertEqual((status["application"], status["signal"], status["state"]), ("orders", "ok", "healthy"))

    def test_stale_and_missing_baselines(self):
        app = applications.Endpoint(name="store", port=18232)
        now = datetime.now(UTC) - timedelta(seconds=90)
        with self.history.connect() as db:
            applications.register(db, app)
            for second in (0, 5, 10, 50, 55, 60):
                applications.observe(db, app, "ok" if second == 0 else "unreachable",
                                     now + timedelta(seconds=second))
            self.assertEqual(applications.listing(db)[1].state, "unknown")
        report, = self.history.reports(application="store")
        self.assertEqual(report["evidence"]["baseline"], {})
        self.assertEqual(report["evidence"]["signal"], "unreachable")
