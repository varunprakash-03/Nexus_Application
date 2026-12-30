import unittest
from uuid import uuid4

import httpx

from server import Gateway, MAX_BYTES


class GatewayTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.requests = []
        self.response = httpx.Response(200, json=[])

        def handler(request):
            self.requests.append(request)
            return self.response

        self.gateway = Gateway(18087, httpx.MockTransport(handler))
        self.id = str(uuid4())
        self.incident = {
            "application": "nexus",
            "id": self.id, "target": "object-storage", "origin": "lab", "investigations": [],
            "firstFailure": "2026-01-01T10:00:00Z", "detected": "2026-01-01T10:00:12Z",
            "resolved": "2026-01-01T10:00:34Z",
        }

    async def test_fixed_route_and_page_bounds(self):
        args = {"application": "nexus", "origin": "lab", "target": "object-storage", "limit": 5, "offset": 2}
        await self.gateway.invoke("get_incident_history", args)
        request, = self.requests
        self.assertEqual(request.method, "GET")
        self.assertEqual(request.url.host, "127.0.0.1")
        self.assertEqual(request.url.port, 18087)
        self.assertEqual(request.url.path, "/incidents/history")
        self.assertEqual(dict(request.url.params), {k: str(v) for k, v in args.items()})
        self.assertNotIn("authorization", request.headers)
        self.assertNotIn("cookie", request.headers)

    async def test_invalid_calls_never_reach_http(self):
        with self.assertRaises(ValueError):
            Gateway(5432)
        for name, args in [
            ("get_incident_history", {"limit": True}),
            ("get_incident_history", {"offset": -1}),
            ("get_incident_history", {"origin": "other"}),
            ("get_incident_history", {"application": "../nexus"}),
            ("get_active_incidents", {"url": "http://example.invalid"}),
            ("get_incident_details", {"incident_id": "../incidents"}),
            ("get_investigation_report", {"investigation_id": self.id, "query": "anything"}),
            ("write_incident", {}),
        ]:
            with self.assertRaises((ValueError, KeyError)):
                await self.gateway.invoke(name, args)
        self.assertFalse(self.requests)

    async def test_redirect_is_not_followed(self):
        self.response = httpx.Response(302, headers={"location": "http://example.invalid/"})
        with self.assertRaises(httpx.HTTPStatusError):
            await self.gateway.invoke("get_active_incidents", {})
        self.assertEqual(len(self.requests), 1)

    async def test_reject_wrong_application(self):
        self.response = httpx.Response(200, json=self.incident)
        with self.assertRaises(ValueError):
            await self.gateway.invoke("get_incident_details", {"application": "orders", "incident_id": self.id})
        self.assertEqual(self.requests[0].url.params["application"], "orders")
        self.response = httpx.Response(200, json=[self.incident])
        with self.assertRaises(ValueError):
            await self.gateway.invoke("get_incident_history", {"application": "orders"})

    async def test_http_application_comparison(self):
        self.response = httpx.Response(200, json={
            "application": "orders", "id": self.id, "incident_id": str(uuid4()), "origin": "development",
            "detected": self.incident["detected"], "resolved": None, "saved_at": self.incident["detected"],
            "reviews": [], "assessment": "The application health endpoint failed three consecutive checks.",
            "evidence": {"target": "http-health", "signal": "server-error",
                         "baseline": {}, "current": {"http-health": "unavailable"}},
        })
        result = await self.gateway.invoke("compare_baseline", {"application": "orders", "investigation_id": self.id})
        self.assertEqual(result["application"], "orders")
        self.assertEqual(list(result["readings"]), ["http-health"])
        self.assertIsNone(result["readings"]["http-health"]["changed"])

    async def test_no_unexpected_fields_or_resolved_active(self):
        self.response = httpx.Response(200, json=[dict(self.incident, raw_log="private marker")])
        response = await self.gateway.invoke("get_incident_history", {})
        self.assertNotIn("private marker", str(response))
        self.response = httpx.Response(200, json=[self.incident])
        with self.assertRaises(ValueError):
            await self.gateway.invoke("get_active_incidents", {})

    async def test_malformed_oversize_and_wrong_identity(self):
        for response in [httpx.Response(200, json=self.incident),
                         httpx.Response(200, text="untrusted"),
                         httpx.Response(200, json={"id": "x" * MAX_BYTES})]:
            self.response = response
            with self.assertRaises(ValueError):
                await self.gateway.invoke("get_incident_details", {"incident_id": str(uuid4())})

    async def test_compare_preserves_unknowns(self):
        self.response = httpx.Response(200, json={
            "application": "nexus",
            "id": self.id, "incident_id": str(uuid4()), "origin": "lab",
            "detected": self.incident["detected"], "resolved": self.incident["resolved"],
            "saved_at": self.incident["resolved"], "reviews": [],
            "assessment": "Nexus lost bucket access.",
            "evidence": {"target": "object-storage", "warning": True, "span": True,
                         "baseline": {"object-storage": "healthy"},
                         "current": {"object-storage": "unavailable", "backup-login": "healthy"}},
        })
        result = await self.gateway.invoke("compare_baseline", {"investigation_id": self.id})
        self.assertTrue(result["readings"]["object-storage"]["changed"])
        self.assertIsNone(result["readings"]["backup-login"]["changed"])
        self.assertIsNone(result["readings"]["nexus-health"]["changed"])
