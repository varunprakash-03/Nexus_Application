"""Local PostgreSQL archive. No model calls or application database access."""
import asyncio
from contextlib import asynccontextmanager
from datetime import datetime
import json
import logging
from pathlib import Path
from typing import Literal
from uuid import UUID, uuid4, uuid5

import httpx
import psycopg
from psycopg.rows import dict_row
from psycopg.types.json import Jsonb
from fastapi import HTTPException, Query
from fastapi.responses import JSONResponse
from pydantic import BaseModel

from investigator import Incident, Report, Sources, assessment, create_app, snapshot
from providers import MODELS, Review, Snapshot, Target
import applications
from applications import Application, HttpEvidence, Name

ROOT = Path(__file__).resolve().parents[2]
LAB = ROOT / "frontend/employee-portal/test-results"
PASSWORD = ROOT / "infrastructure/history/secrets/investigator"
DDL = Path(__file__).with_suffix(".sql").read_text(encoding="utf-8")
log = logging.getLogger("uvicorn.error")
Origin = Literal["lab", "development"]


class ArchivedIncident(Incident):
    origin: Origin
    project: UUID | None
    investigations: list[UUID]


class ArchivedReview(BaseModel):
    id: UUID
    provenance: Literal["operator", "live", "replay"]
    saved_at: datetime
    result: Review


class ArchivedInvestigation(BaseModel):
    application: Name
    id: UUID
    incident_id: UUID
    origin: Origin
    detected: datetime
    resolved: datetime | None
    saved_at: datetime
    evidence: Snapshot | HttpEvidence
    assessment: str
    next_check: str
    reviews: list[ArchivedReview]


def connect():
    return psycopg.connect(host="127.0.0.1", port=35432, dbname="investigations",
                           user="cm_investigator", password=PASSWORD.read_text().strip(),
                           connect_timeout=3, row_factory=dict_row,
                           options="-c search_path=investigation_history -c timezone=UTC -c statement_timeout=5000")


def save_event(db, incident, project=None):
    if incident.application != "nexus" or incident.target == "http-health":
        raise ValueError("Only Nexus events can enter this importer")
    origin = "lab" if project else "development"
    row = db.execute("""
        INSERT INTO incidents AS i (id,origin,project,target,first_failure,detected,resolved)
        VALUES (%s,%s,%s,%s,%s,%s,%s)
        ON CONFLICT (id) DO UPDATE SET resolved=COALESCE(i.resolved, EXCLUDED.resolved)
        WHERE i.application='nexus' AND i.origin=EXCLUDED.origin AND i.project IS NOT DISTINCT FROM EXCLUDED.project
          AND i.target=EXCLUDED.target AND i.detected=EXCLUDED.detected
          AND i.first_failure=EXCLUDED.first_failure
        RETURNING id""", (incident.id, origin, project, incident.target, incident.firstFailure,
                          incident.detected, incident.resolved)).fetchone()
    if not row:
        raise ValueError("Conflicting incident identity")


def save_report(db, report_id, report):
    observed = snapshot(report.incident, report.baseline, report.current, report.evidence)
    # Persist only validated readings and flags. Never import arbitrary text from lab files.
    db.execute("""INSERT INTO investigations (id,incident_id,evidence) VALUES (%s,%s,%s)
                  ON CONFLICT (id) DO NOTHING""",
               (report_id, report.incident.id, Jsonb(observed.model_dump())))


def save_review(db, review_id, report_id, provenance, result):
    if result.model != MODELS[result.provider] or not set(result.tools) <= {
            "check_download", "compare_probes", "diagnose", "compare_baseline", "get_investigation_report"}:
        raise ValueError("Unexpected provider metadata")
    db.execute("""INSERT INTO reviews (id,investigation_id,provenance,result) VALUES (%s,%s,%s,%s)
                  ON CONFLICT (id) DO NOTHING""",
               (review_id, report_id, provenance, Jsonb(result.model_dump())))


def lab_file(db, path):
    project = UUID(path.parent.name.removeprefix("cm-lab-"))
    if path.parent.name != f"cm-lab-{project}" or path.resolve() != path.absolute():
        raise ValueError("Invalid lab directory")
    if path.stat().st_size > 256_000:
        raise ValueError("Unexpected lab file size")
    payload = json.loads(path.read_text(encoding="utf-8"))
    if payload["project"] != path.parent.name:
        raise ValueError("Project mismatch")
    events = [Incident.model_validate(item) for item in payload["incidents"]]
    for event in events:
        if not event.resolved:
            raise ValueError("Incomplete lab")
        save_event(db, event, project)
    if not payload.get("investigation"):
        return
    report = Report.model_validate(payload["investigation"])
    if not any(event.model_copy(update={"resolved": None}) == report.incident for event in events):
        raise ValueError("Report mismatch")
    report_id = uuid5(project, str(report.incident.id))
    save_report(db, report_id, report)
    for receipt in path.parent.glob("review-*.json"):
        if receipt.resolve() != receipt.absolute() or receipt.stat().st_size > 8192:
            continue
        try:
            item = json.loads(receipt.read_text(encoding="utf-8"))
            if UUID(item["incident_id"]) != report.incident.id or item["provenance"] not in ("operator", "replay"):
                continue
            save_review(db, UUID(receipt.stem[7:]), report_id, item["provenance"],
                        Review.model_validate(item["result"]))
        except (KeyError, ValueError, TypeError, AttributeError):
            log.warning("Invalid lab review skipped")


class History:
    def __init__(self, source, folder=LAB, connection=connect):
        self.source, self.folder, self.connect = source, folder, connection
        self.imported = {}
        self.seen = {}

    def refresh(self):
        for path in self.folder.glob("cm-lab-*/result.json"):
            try:
                stamp = (path.stat().st_mtime_ns, path.parent.stat().st_mtime_ns)
                if self.imported.get(path) == stamp:
                    continue
                with self.connect() as db:
                    lab_file(db, path)
                self.imported[path] = stamp
            except (KeyError, ValueError, TypeError, OSError, psycopg.IntegrityError, psycopg.DataError):
                log.warning("Skipped invalid or incomplete lab result")
        try:
            events = self.source.events()
        except HTTPException:
            return
        changes = [event for event in events if event.id not in self.seen or self.seen[event.id] != event.resolved]
        if changes:
            with self.connect() as db:
                for event in changes:
                    save_event(db, event)
        self.seen = {event.id: event.resolved for event in events}

    @asynccontextmanager
    async def lifespan(self, api):
        with self.connect() as db:
            db.execute(DDL)
        await asyncio.to_thread(self.refresh)
        stop = asyncio.Event()

        async def collect():
            while not stop.is_set():
                try:
                    await asyncio.wait_for(stop.wait(), 10)
                except TimeoutError:
                    try:
                        await asyncio.to_thread(self.refresh)
                    except (psycopg.Error, ValueError, OSError):
                        log.warning("History refresh failed. Retrying on the next poll.")

        async def monitor():
            while not stop.is_set():
                try:
                    await applications.sample(self.connect)
                except (psycopg.Error, ValueError, OSError):
                    log.warning("Application sampling failed.")
                try:
                    await asyncio.wait_for(stop.wait(), 5)
                except TimeoutError:
                    continue

        tasks = [asyncio.create_task(collect()), asyncio.create_task(monitor())]
        try:
            yield
        finally:
            stop.set()
            await asyncio.gather(*tasks)

    def save_live(self, report):
        report_id = uuid4()
        with self.connect() as db:
            save_event(db, report.incident)
            save_report(db, report_id, report)
            if report.provider_review:
                save_review(db, uuid4(), report_id, "live", report.provider_review)
        return report_id

    def active(self, application):
        with self.connect() as db:
            applications.require(db, application)
            return db.execute("""SELECT application,id,target,first_failure AS "firstFailure",detected,resolved
                                 FROM incidents WHERE application=%s AND resolved IS NULL""",
                              (application,)).fetchall()

    def incidents(self, incident_id=None, origin=None, target=None, limit=50, offset=0, application="nexus"):
        with self.connect() as db:
            applications.require(db, application)
            return db.execute("""
                SELECT i.application,i.id, origin, project, target, first_failure AS "firstFailure", detected, resolved,
                    ARRAY(SELECT id FROM investigations WHERE incident_id=i.id ORDER BY saved_at DESC) AS investigations
                FROM incidents i WHERE i.application=%(application)s AND (%(id)s::uuid IS NULL OR i.id=%(id)s)
                    AND (%(origin)s::text IS NULL OR origin=%(origin)s)
                    AND (%(target)s::text IS NULL OR target=%(target)s)
                ORDER BY detected DESC,i.id LIMIT %(limit)s OFFSET %(offset)s""",
                dict(application=application,id=incident_id, origin=origin, target=target, limit=limit, offset=offset)).fetchall()

    def reports(self, report_id=None, incident_id=None, limit=50, offset=0, application="nexus"):
        with self.connect() as db:
            applications.require(db, application)
            rows = db.execute("""
                SELECT i.application,r.id,r.incident_id,i.origin,i.detected,i.resolved,r.saved_at,r.evidence,
                    COALESCE((SELECT jsonb_agg(to_jsonb(v) ORDER BY v.saved_at) FROM reviews v
                              WHERE v.investigation_id=r.id),'[]') AS reviews
                FROM investigations r JOIN incidents i ON i.id=r.incident_id
                WHERE i.application=%(application)s AND (%(id)s::uuid IS NULL OR r.id=%(id)s)
                    AND (%(incident)s::uuid IS NULL OR i.id=%(incident)s)
                ORDER BY i.detected DESC,r.saved_at DESC,r.id LIMIT %(limit)s OFFSET %(offset)s""",
                dict(application=application,id=report_id, incident=incident_id, limit=limit, offset=offset)).fetchall()
        for row in rows:
            if application == "nexus":
                row["assessment"], row["next_check"] = assessment(Snapshot.model_validate(row["evidence"]))
            else:
                row["assessment"] = applications.HTTP_ASSESSMENT
                row["next_check"] = "Check the application process and its health route."
        return rows

    def register(self, api):
        @api.get("/applications")
        def registered() -> list[Application]:
            with self.connect() as db:
                return applications.listing(db)

        @api.exception_handler(psycopg.Error)
        async def unavailable(request, exc):
            return JSONResponse(status_code=503, content={"detail": "History database unavailable"})

        @api.get("/incidents/history")
        def incidents(application: Name = "nexus", origin: Origin | None = None,
                      target: Target | Literal["http-health"] | None = None,
                      limit: int = Query(50, ge=1, le=100), offset: int = Query(0, ge=0)) -> list[ArchivedIncident]:
            return self.incidents(application=application, origin=origin, target=target, limit=limit, offset=offset)

        @api.get("/incidents/{incident_id}")
        def incident(incident_id: UUID, application: Name = "nexus") -> ArchivedIncident:
            rows = self.incidents(incident_id, application=application)
            if not rows:
                raise HTTPException(404, "Incident not archived")
            return rows[0]

        @api.get("/investigations/history")
        def reports(application: Name = "nexus", incident_id: UUID | None = None, limit: int = Query(50, ge=1, le=100),
                    offset: int = Query(0, ge=0)) -> list[ArchivedInvestigation]:
            return self.reports(application=application,incident_id=incident_id, limit=limit, offset=offset)

        @api.get("/investigations/{investigation_id}")
        def report(investigation_id: UUID, application: Name = "nexus") -> ArchivedInvestigation:
            rows = self.reports(investigation_id, application=application)
            if not rows:
                raise HTTPException(404, "Investigation not archived")
            return rows[0]


def default_app(ollama=None):
    source = Sources(httpx.Client(timeout=4, trust_env=False))
    return create_app(source, ollama=ollama, history=History(source))


def local_app():
    return default_app(httpx.Client(timeout=60, trust_env=False))
