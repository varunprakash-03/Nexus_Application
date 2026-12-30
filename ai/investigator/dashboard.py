"""Loopback-only operator dashboard. No generic URL forwarding or inference."""
import asyncio
from datetime import UTC, datetime
from typing import Literal

import httpx
import psycopg
from fastapi import FastAPI, HTTPException, Request
from fastapi.staticfiles import StaticFiles
from starlette.middleware.trustedhost import TrustedHostMiddleware

from applications import Name, enable
from history import ROOT, connect

app = FastAPI(openapi_url=None)
app.add_middleware(TrustedHostMiddleware, allowed_hosts=["127.0.0.1", "testserver"])
API = "http://127.0.0.1:18087"
DETECTOR = "http://127.0.0.1:18085/api/status"


@app.middleware("http")
async def headers(request, call_next):
    response = await call_next(request)
    response.headers["Content-Security-Policy"] = (
        "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'")
    response.headers["Cache-Control"] = "no-store"
    response.headers["X-Content-Type-Options"] = "nosniff"
    return response


async def fetch(client, path, **params):
    response = await client.get(path, params=params)
    response.raise_for_status()
    return response.json()


async def history(client, path, application):
    items = []
    for offset in range(0, 1000, 100):
        page = await fetch(client, API + path, application=application, limit=100, offset=offset)
        if not isinstance(page, list) or any(row["application"] != application for row in page):
            raise ValueError
        items.extend(page)
        if len(page) < 100:
            break
    return list({item["id"]: item for item in items}.values())


async def probes(client):
    try:
        readings = await fetch(client, DETECTOR)
        return [{"target": item["target"], "state": item["state"], "checked": item["checkedAt"]}
                for item in readings]
    except (httpx.HTTPError, KeyError, ValueError, TypeError):
        return []


@app.get("/api/overview")
async def overview(application: Name = "nexus"):
    try:
        async with asyncio.timeout(8), httpx.AsyncClient(trust_env=False, timeout=4) as client:
            apps = await fetch(client, API + "/applications")
            selected = next((a for a in apps if a["application"] == application), None)
            if not selected:
                raise HTTPException(404, "Application not registered")
            incidents, reports = await asyncio.gather(
                history(client, "/incidents/history", application),
                history(client, "/investigations/history", application))
            checks = await probes(client) if application == "nexus" else [
                {"target": "http-health", "state": selected["state"], "checked": selected["checked"]}]
            try:
                active = await fetch(client, API + "/incidents", application=application)
                if any(event["application"] != application for event in active):
                    raise ValueError
            except (httpx.HTTPError, KeyError, ValueError, TypeError):
                active = None
            return dict(application=application, apps=apps, incidents=incidents, reports=reports,
                        probes=checks, active=active, updated=datetime.now(UTC))
    except (TimeoutError, httpx.HTTPError, KeyError, ValueError, TypeError):
        raise HTTPException(503, "History service unavailable") from None


@app.post("/api/monitor/{name}/{action}")
def control(name: Name, action: Literal["pause", "resume"], request: Request):
    # Only an explicit same-origin browser action can change a registered local monitor.
    if (request.headers.get("origin") != "http://127.0.0.1:18088"
            or request.headers.get("x-chaosmind-action") != action or name == "nexus"):
        raise HTTPException(403, "Operator action required")
    try:
        with connect() as db:
            enable(db, name, action == "resume")
        return {"application": name, "enabled": action == "resume"}
    except ValueError:
        raise HTTPException(409, "Refresh the monitor state.") from None
    except (psycopg.Error, OSError):
        raise HTTPException(503, "History database unavailable") from None


app.mount("/", StaticFiles(directory=ROOT / "frontend/chaosmind-dashboard/dist", html=True,
                           check_dir=False), name="dashboard")
