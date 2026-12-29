"""Operator controls use fake stores. No real monitor changes during tests."""
from unittest import TestCase
from unittest.mock import patch, AsyncMock

from fastapi.testclient import TestClient

from dashboard import app


class DashboardTests(TestCase):
    def setUp(self):
        self.client = TestClient(app)
        self.headers = {"origin": "http://127.0.0.1:18088", "x-chaosmind-action": "pause"}

    @patch("dashboard.connect")
    def test_control_boundary(self, connect):
        for name, headers in [
            ("orders", {}),
            ("orders", {**self.headers, "origin": "http://example.org"}),
            ("orders", {**self.headers, "x-chaosmind-action": "resume"}),
            ("nexus", self.headers),
        ]:
            response = self.client.post(f"/api/monitor/{name}/pause", headers=headers)
            self.assertEqual(response.status_code, 403)
        connect.assert_not_called()

    @patch("dashboard.enable")
    @patch("dashboard.connect")
    def test_local_pause(self, connect, enable):
        response = self.client.post("/api/monitor/orders/pause", headers=self.headers)
        self.assertEqual(response.status_code, 200)
        enable.assert_called_once_with(connect.return_value.__enter__.return_value, "orders", False)

    @patch("dashboard.fetch", new_callable=AsyncMock)
    def test_no_cross_application_result(self, fetch):
        fetch.side_effect = [[{"application": "orders", "state": "healthy", "checked": None}],
                             [{"application": "nexus", "id": "private"}], []]
        r = self.client.get("/api/overview?application=orders")
        self.assertEqual(r.status_code, 503)
        self.assertNotIn("private", r.text)
