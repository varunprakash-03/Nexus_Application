import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from uuid import uuid4

from evaluate import archive, synthetic, STORAGE, HEALTHY, DOWN
from providers import MODELS, Review


class EvaluationTests(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.event = dict(id=str(uuid4()), target=STORAGE, firstFailure="2026-01-01T01:00:00Z",
                          detected="2026-01-01T01:01:00Z")
        self.report = dict(incident=self.event, baseline=HEALTHY, current=DOWN,
                           evidence=[], limitations=[], assessment="private fixture", next_check="")

    def save(self, victim="objects", report=True):
        folder = self.root / f"cm-lab-{uuid4()}"
        folder.mkdir()
        payload = dict(project=folder.name, incidentId=self.event["id"],
                       incidents=[dict(self.event, resolved="2026-01-01T01:02:00Z")])
        if victim:
            payload["victim"] = victim
        if report:
            payload["investigation"] = self.report
        (folder / "result.json").write_text(json.dumps(payload))
        return folder

    def test_synthetic(self):
        checks = synthetic()
        self.assertEqual(checks["failed_cases"], [])
        self.assertEqual(checks["abstentions_required"], 10)
        self.assertEqual(checks["alarm_only_correct"], 3)
        self.assertEqual(archive(self.root)[1]["attempts"], 0)

    def test_label_independent_of_detector_and_prediction(self):
        self.save("primary")
        self.save("primary")
        self.save(None)
        lab, _ = archive(self.root)
        self.assertEqual(lab["rules_correct"], 0)
        self.assertEqual(lab["with_report"], 1)
        self.assertEqual(lab["invalid_or_duplicate"], 1)
        self.assertEqual(lab["unlabelled"], 1)
        self.assertNotIn("private fixture", json.dumps(lab))

    def test_missing_report_and_mismatched_event(self):
        self.save(report=False)
        self.report["incident"] = dict(self.event, id=str(uuid4()))
        self.event["id"] = str(uuid4())
        self.save()
        lab, _ = archive(self.root)
        self.assertEqual(lab["labelled"], 1)
        self.assertEqual(lab["with_report"], 0)
        self.assertEqual(lab["invalid_or_duplicate"], 1)

    def test_review_denominators(self):
        folder = self.save()
        for status in ("accepted", "unsupported", "unavailable", "accepted"):
            review = Review(provider="gemini", model=MODELS["gemini"], requests=1,
                            status=status, usage_complete=status != "unavailable",
                            finding=STORAGE if status == "accepted" else "insufficient")
            record = dict(incident_id=self.event["id"], provenance="replay", result=review.model_dump())
            (folder / f"review-{uuid4()}.json").write_text(json.dumps(record))
        record["incident_id"] = str(uuid4())
        (folder / f"review-{uuid4()}.json").write_text(json.dumps(record))
        (folder / f"review-{uuid4()}.json").write_text("broken")
        _, model = archive(self.root)
        self.assertEqual(model["attempts"], 4)
        self.assertEqual(model["distinct_incidents"], 1)
        self.assertEqual(model["correct"], 2)
        self.assertEqual(model["accepted_abstentions"], 0)
        self.assertEqual(model["incomplete_usage"], 1)
        self.assertEqual(model["skipped_receipts"], 2)
