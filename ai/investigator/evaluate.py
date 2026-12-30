"""Offline probe attribution checks. Never contact the detector or a provider."""
import json
from uuid import UUID

from investigator import Incident, Report, snapshot
from providers import MODELS, Review, Snapshot
from replay import LAB

STORAGE, PRIMARY, BACKUP = "object-storage", "nexus-health", "backup-login"
EXPECTED = {"objects": STORAGE, "primary": PRIMARY}
ABSTAIN = "insufficient"
HEALTHY = dict.fromkeys((STORAGE, PRIMARY, BACKUP), "healthy")
DOWN = {**HEALTHY, STORAGE: "unavailable"}


def cases():
    # Explicit expected findings, including ambiguous cases with a warning and 503.
    for target in HEALTHY:
        yield target, target, Snapshot(target=target, baseline=HEALTHY,
                                      current={**HEALTHY, target: "unavailable"},
                                      warning=False, span=False)
    for name, baseline, current in [
        ("healthy", HEALTHY, HEALTHY),
        ("no-baseline", {}, DOWN),
        ("already-down", DOWN, DOWN),
        ("no-current", HEALTHY, {}),
        ("missing-peer", HEALTHY, {STORAGE: "unavailable", PRIMARY: "healthy"}),
        ("unknown-peer", HEALTHY, {**DOWN, PRIMARY: "unknown"}),
        ("multiple-down", HEALTHY, {**DOWN, BACKUP: "unavailable"}),
        ("other-target", HEALTHY, {**HEALTHY, PRIMARY: "unavailable"}),
        ("recovering", HEALTHY, {**DOWN, STORAGE: "recovering"}),
        ("degraded", HEALTHY, {**DOWN, STORAGE: "degraded"}),
    ]:
        yield name, ABSTAIN, Snapshot(target=STORAGE, baseline=baseline, current=current,
                                      warning=True, span=True)


def synthetic():
    failures = []
    total = alarm_hits = ambiguous = unsafe = 0
    for name, expected, evidence in cases():
        total += 1
        alarm_hits += evidence.target == expected
        observed = evidence.supported()
        if expected == ABSTAIN:
            ambiguous += 1
            unsafe += observed != ABSTAIN
        if observed != expected:
            failures.append(name)
    return dict(cases=total, alarm_only_correct=alarm_hits, rules_correct=total - len(failures),
                abstentions_required=ambiguous, unsafe_findings=unsafe, failed_cases=failures)


def read_record(path, limit):
    if path.resolve() != path.absolute() or path.stat().st_size > limit:
        raise ValueError
    data = json.loads(path.read_text(encoding="utf-8-sig"))
    if not isinstance(data, dict):
        raise ValueError
    return data


def receipt(path, incident):
    uid = UUID(path.stem.removeprefix("review-"))
    data = read_record(path, 8192)
    if UUID(str(data["incident_id"])) != incident or data["provenance"] not in ("operator", "replay"):
        raise ValueError
    review = Review.model_validate(data["result"], strict=True)
    if (review.provider != "gemini" or review.model != MODELS["gemini"]
            or review.requests not in (1, 2) or min(review.input_tokens, review.output_tokens) < 0
            or not {"status", "finding", "input_tokens", "output_tokens", "usage_complete"}
            <= review.model_fields_set):
        raise ValueError
    return uid, data["provenance"], review


INVALID = (OSError, ValueError, KeyError, TypeError, RecursionError)


def archive(root):
    runs = dict(unlabelled=0, detector_controls=0, controls_with_incidents=0,
                invalid_or_duplicate=0, labelled=0, with_report=0, rules_correct=0,
                rules_abstained=0, by_expected_probe={})
    model = dict(attempts=0, distinct_incidents=0, correct=0, accepted=0, unsupported=0,
                 unavailable=0, accepted_abstentions=0, operator=0, replay=0,
                 requests=0, recorded_tokens=0, incomplete_usage=0, skipped_receipts=0)
    seen, receipts, reviewed = set(), set(), set()
    for path in sorted(root.glob("cm-lab-*/result.json")):
        try:
            data = read_record(path, 1024 * 1024)
            if data["project"] != path.parent.name:
                raise ValueError
            project = UUID(data["project"].removeprefix("cm-lab-"))
            if data["project"] != f"cm-lab-{project}":
                raise ValueError
            if "victim" not in data:
                runs["unlabelled"] += 1
                continue
            if not isinstance(data["incidents"], list):
                raise ValueError
            events = [Incident.model_validate(item) for item in data["incidents"]]
            if any(e.application != "nexus" or not e.resolved for e in events):
                raise ValueError
            if data["victim"] == "detector":
                runs["detector_controls"] += 1
                runs["controls_with_incidents"] += bool(data["incidents"])
                continue
            expected = EXPECTED[data["victim"]]
            incident = UUID(str(data["incidentId"]))
            matches = [e for e in events if e.id == incident]
            if incident in seen or len(matches) != 1:
                raise ValueError
            report = data.get("investigation")
            if report is not None:
                report = Report.model_validate(report)
                if report.incident != matches[0].model_copy(update={"resolved": None}):
                    raise ValueError
                evidence = snapshot(report.incident, report.baseline, report.current, report.evidence)
        except INVALID:
            runs["invalid_or_duplicate"] += 1
            continue
        seen.add(incident)
        runs["labelled"] += 1
        counts = runs["by_expected_probe"].setdefault(expected, dict(runs=0, reports=0))
        counts["runs"] += 1
        if report is None:
            continue
        counts["reports"] += 1
        runs["with_report"] += 1
        finding = evidence.supported()
        runs["rules_correct"] += finding == expected
        runs["rules_abstained"] += finding == ABSTAIN
        for file in sorted(path.parent.glob("review-*.json")):
            try:
                uid, source, review = receipt(file, incident)
                if uid in receipts:
                    raise ValueError
            except INVALID:
                model["skipped_receipts"] += 1
                continue
            receipts.add(uid)
            reviewed.add(incident)
            model["attempts"] += 1
            model[source] += 1
            model[review.status] += 1
            if review.status == "accepted":
                model["correct"] += review.finding == expected
                model["accepted_abstentions"] += review.finding == ABSTAIN
            model["requests"] += review.requests
            model["recorded_tokens"] += review.input_tokens + review.output_tokens
            model["incomplete_usage"] += not review.usage_complete
    model["distinct_incidents"] = len(reviewed)
    return runs, model


if __name__ == "__main__":
    checks = synthetic()
    lab, gemini = archive(LAB)
    print(json.dumps(dict(synthetic=checks, lab=lab, archived_gemini=gemini), indent=2))
    raise SystemExit(bool(checks["failed_cases"]))
