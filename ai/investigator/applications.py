"""Operator-managed HTTP probes for additional fictional loopback applications."""
import asyncio
from datetime import UTC, datetime, timedelta
from typing import Annotated, Literal
from uuid import uuid4

import httpx
from fastapi import HTTPException
from psycopg.types.json import Jsonb
from pydantic import BaseModel, Field, StrictInt, TypeAdapter

Name = Annotated[str, Field(pattern=r"^[a-z][a-z0-9-]{0,31}$")]
Signal = Literal["ok", "server-error", "unreachable", "invalid"]
State = Literal["external", "paused", "unknown", "healthy", "degraded", "unavailable", "recovering"]
HTTP_TARGET = "http-health"
HTTP_ASSESSMENT = "The application health endpoint failed three consecutive checks."


class Endpoint(BaseModel, extra="forbid"):
    name: Name
    port: Annotated[StrictInt, Field(ge=1024, le=65535)]
    path: str = Field(default="/health", pattern=r"^/[A-Za-z0-9_-]+(/[A-Za-z0-9_-]+)*$", max_length=128)


class Application(BaseModel):
    application: Name
    state: State
    checked: datetime | None
    signal: Signal | None


class HttpEvidence(BaseModel, extra="forbid"):
    target: Literal["http-health"] = "http-health"
    baseline: dict[Literal["http-health"], Literal["healthy"]]
    current: dict[Literal["http-health"], Literal["unavailable"]]
    signal: Literal["unreachable", "server-error"]


def register(db, endpoint):
    if endpoint.name == "nexus":
        raise ValueError("Nexus is managed by its Java detector.")
    row = db.execute("""INSERT INTO applications(name,port,path) VALUES (%s,%s,%s)
        ON CONFLICT DO NOTHING RETURNING name""", (endpoint.name, endpoint.port, endpoint.path)).fetchone()
    if not row:
        raise ValueError("This application or endpoint is already registered.")


def enable(db, name, enabled):
    if not db.execute("""UPDATE applications SET enabled=%s,checked=NULL,signal=NULL,
            failed_since=NULL,failures=0,successes=0,last_ok=NULL
            WHERE name=%s AND name<>'nexus' AND enabled<>%s RETURNING name""",
            (enabled, name, enabled)).fetchone():
        raise ValueError("Unknown application or already in the requested state.")


def require(db, name):
    if not db.execute("SELECT 1 FROM applications WHERE name=%s", (name,)).fetchone():
        raise HTTPException(404, "Unknown application")


def listing(db):
    rows = db.execute("""SELECT a.name AS application, checked, signal,
        CASE WHEN name='nexus' THEN 'external' WHEN NOT enabled THEN 'paused'
        WHEN checked IS NULL OR checked < now()-interval '20 seconds' THEN 'unknown'
        WHEN i.id IS NOT NULL THEN CASE WHEN successes>0 THEN 'recovering' ELSE 'unavailable' END
        WHEN failures>0 THEN 'degraded' WHEN signal='ok' THEN 'healthy' ELSE 'unknown' END AS state
        FROM applications a LEFT JOIN incidents i ON i.application=a.name
            AND i.target='http-health' AND i.resolved IS NULL ORDER BY a.name""").fetchall()
    return [Application.model_validate(row) for row in rows]


async def probe(endpoint, transport=None):
    # Never follow redirects, forward credentials, use proxies or retain response bodies.
    url = f"http://127.0.0.1:{endpoint.port}{endpoint.path}"
    try:
        async with asyncio.timeout(2), httpx.AsyncClient(
                trust_env=False, follow_redirects=False, transport=transport) as client:
            async with client.stream("GET", url) as response:
                if response.is_success:
                    return "ok"
                return "server-error" if response.is_server_error else "invalid"
    except (TimeoutError, httpx.HTTPError):
        return "unreachable"


def observe(db, endpoint, signal, now):
    signal = TypeAdapter(Signal).validate_python(signal)
    app = db.execute("""SELECT * FROM applications WHERE name=%s AND port=%s AND path=%s
        AND enabled FOR UPDATE""", (endpoint.name, endpoint.port, endpoint.path)).fetchone()
    if not app or (app["checked"] and now - app["checked"] < timedelta(seconds=5)):
        return
    fresh = app["checked"] and now - app["checked"] <= timedelta(seconds=20)
    failures = successes = 0
    first = None
    last_ok = app["last_ok"] if fresh else None
    if signal == "ok":
        successes = min(3, app["successes"] + 1) if fresh else 1
        last_ok = now
        if successes == 3:
            db.execute("""UPDATE incidents SET resolved=%s WHERE application=%s
                        AND target='http-health' AND resolved IS NULL""", (now, endpoint.name))
    elif signal != "invalid":
        failures = min(3, app["failures"] + 1) if fresh else 1
        first = app["failed_since"] if failures > 1 else now
        if failures == 3:
            incident = uuid4()
            inserted = db.execute("""INSERT INTO incidents(id,application,origin,target,first_failure,detected)
                VALUES (%s,%s,'development','http-health',%s,%s) ON CONFLICT DO NOTHING RETURNING id""",
                (incident, endpoint.name, first, now)).fetchone()
            if inserted:
                evidence = HttpEvidence(baseline={HTTP_TARGET: "healthy"} if last_ok and
                    first - last_ok <= timedelta(seconds=20) else {},
                    current={HTTP_TARGET: "unavailable"}, signal=signal)
                db.execute("INSERT INTO investigations(id,incident_id,evidence) VALUES (%s,%s,%s)",
                           (uuid4(), incident, Jsonb(evidence.model_dump())))
    db.execute("""UPDATE applications SET signal=%s,checked=%s,last_ok=%s,failed_since=%s,
                  failures=%s,successes=%s WHERE name=%s""",
               (signal, now, last_ok, first, failures, successes, endpoint.name))


def endpoints(connection):
    with connection() as db:
        rows = db.execute("SELECT name,port,path FROM applications WHERE enabled AND name<>'nexus'").fetchall()
    return [Endpoint.model_validate(row) for row in rows]


async def sample(connection):
    checks = await asyncio.to_thread(endpoints, connection)
    semaphore = asyncio.Semaphore(8)

    async def check(endpoint):
        async with semaphore:
            signal = await probe(endpoint)
            return endpoint, signal, datetime.now(UTC)

    def store(results):
        with connection() as db:
            for args in results:
                observe(db, *args)

    if checks:
        await asyncio.to_thread(store, await asyncio.gather(*(check(ep) for ep in checks)))
