"""One operator-initiated provider review of an existing lab result."""
import argparse
import json
from pathlib import Path

import httpx
from investigator import Report, snapshot
from providers import MODELS, review


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("path", type=Path)
    parser.add_argument("--provider", required=True, choices=MODELS)
    parser.add_argument("--allow-paid", action="store_true")
    args = parser.parse_args()
    if args.provider == "openai" and not args.allow_paid:
        parser.error("Hosted review requires --allow-paid and OPENAI_API_KEY.")
    try:
        saved = Report.model_validate(json.loads(args.path.read_text(encoding="utf-8"))["investigation"])
        evidence = snapshot(saved.incident, saved.baseline, saved.current, saved.evidence)
    except (OSError, KeyError, TypeError, ValueError):
        parser.error("Expected a local result.json with a valid investigation.")
    with httpx.Client(timeout=60, trust_env=False) as client:
        try:
            result = review(evidence, args.provider, client, allow_paid=args.allow_paid)
        except ValueError:
            parser.error("Check the provider configuration and OPENAI_API_KEY.")
    print(result.model_dump_json(indent=2))
    return 0 if result.status == "accepted" else 1


if __name__ == "__main__":
    raise SystemExit(main())
