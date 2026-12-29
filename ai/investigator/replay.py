"""One operator-initiated provider review of an existing lab result."""
import argparse
import getpass
import json
import os
from pathlib import Path
import sys
import warnings

import httpx
from investigator import Report, snapshot
from providers import MODELS, MAX_TURNS, REPLAY_BUDGET_USD, review


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("path", type=Path)
    parser.add_argument("--provider", required=True, choices=MODELS)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--allow-paid", action="store_true")
    mode.add_argument("--preview", action="store_true")
    args = parser.parse_args()
    if args.provider == "openai" and not (args.allow_paid or args.preview):
        parser.error("Choose --preview for offline inspection or --allow-paid for hosted review.")
    try:
        saved = Report.model_validate(json.loads(args.path.read_text(encoding="utf-8"))["investigation"])
        evidence = snapshot(saved.incident, saved.baseline, saved.current, saved.evidence)
    except (OSError, KeyError, TypeError, ValueError):
        parser.error("Expected a local result.json with a valid investigation.")
    if args.preview:
        print(json.dumps({"provider": args.provider, "model": MODELS[args.provider],
                          "max_requests": MAX_TURNS, "evidence": evidence.model_dump(),
                          "estimated_budget_usd": REPLAY_BUDGET_USD if args.provider == "openai" else None},
                         indent=2))
        return 0
    key = None
    if args.provider == "openai" and not os.getenv("OPENAI_API_KEY"):
        if not sys.stdin.isatty():
            parser.error("Use an interactive terminal or configure OPENAI_API_KEY.")
        with warnings.catch_warnings():
            warnings.simplefilter("error", getpass.GetPassWarning)
            try:
                key = getpass.getpass("OpenAI API key (hidden, this run only): ").strip()
            except (getpass.GetPassWarning, EOFError, OSError):
                parser.error("Hidden key input unavailable. Configure OPENAI_API_KEY.")
        if not key or not key.isascii() or not key.isprintable():
            parser.error("Invalid API key input.")
    with httpx.Client(timeout=60, trust_env=False) as client:
        try:
            result = review(evidence, args.provider, client, allow_paid=args.allow_paid, api_key=key)
        except ValueError:
            parser.error("Check the provider configuration and OPENAI_API_KEY.")
    print(result.model_dump_json(indent=2))
    return 0 if result.status == "accepted" else 1


if __name__ == "__main__":
    raise SystemExit(main())
