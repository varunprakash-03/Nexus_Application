import unittest

import httpx
from pydantic import ValidationError

from applications import Endpoint, probe


class ProbeTests(unittest.IsolatedAsyncioTestCase):
    def test_reject_arbitrary_destinations_and_credentials(self):
        for values in [{"name": "../orders"}, {"port": 80}, {"port": 65536}, {"port": "8050"},
                       {"host": "example.org"}, {"path": "//example.org"}, {"path": "/../admin"},
                       {"path": "/health?token=secret"}, {"path": "/health#fragment"}]:
            with self.assertRaises(ValidationError):
                Endpoint.model_validate({"name": "orders", "port": 8050, **values})

    async def test_only_fixed_loopback_reads(self):
        endpoint = Endpoint(name="orders", port=8050, path="/ready/probe")
        calls = []

        def reply(request):
            calls.append(request)
            return httpx.Response(status, headers={"location": "https://example.org"}, text="private")

        for status, expected in [(200, "ok"), (204, "ok"), (302, "invalid"), (401, "invalid"),
                                 (404, "invalid"), (500, "server-error"), (503, "server-error")]:
            self.assertEqual(await probe(endpoint, httpx.MockTransport(reply)), expected)
        self.assertEqual(len(calls), 7)
        for request in calls:
            self.assertEqual(request.method, "GET")
            self.assertEqual(str(request.url), "http://127.0.0.1:8050/ready/probe")
            self.assertNotIn("authorization", request.headers)
            self.assertNotIn("cookie", request.headers)

    async def test_timeout(self):
        def timeout(request):
            raise httpx.ReadTimeout("private")

        self.assertEqual(await probe(Endpoint(name="orders", port=8050),
                                    httpx.MockTransport(timeout)), "unreachable")
