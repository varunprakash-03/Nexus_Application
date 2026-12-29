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
    mode.add_argument("--confirm-free-tier", action="store_true")
    args = parser.parse_args()
    if args.provider == "gemini" and not (args.preview or args.confirm_free_tier):
        parser.error("Verify Free Tier for this key's project in Google AI Studio, then use --confirm-free-tier.")
    if args.confirm_free_tier and args.provider != "gemini":
        parser.error("Free Tier confirmation is for Gemini only.")
    if args.provider == "openai" and not (args.allow_paid or args.preview):
        parser.error("Choose --preview for offline inspection or --allow-paid for hosted review.")
    try:
        saved = Report.model_validate(json.loads(args.path.read_text(encoding="utf-8"))["investigation"])
        evidence = snapshot(saved.incident, saved.baseline, saved.current, saved.evidence)
    except (OSError, KeyError, TypeError, ValueError):
        parser.error("Expected a local result.json with a valid investigation.")
    if args.preview:
        print(json.dumps({"provider": args.provider, "model": MODELS[args.provider],
                          "max_requests": 1 if args.provider == "gemini" else MAX_TURNS,
                          "evidence": evidence.model_dump(),
                          "estimated_budget_usd": REPLAY_BUDGET_USD if args.provider == "openai" else None},
                         indent=2))
        return 0
    key = None
    key_name = {"gemini": "GEMINI_API_KEY", "openai": "OPENAI_API_KEY"}.get(args.provider)
    if key_name and not os.getenv(key_name):
        if not sys.stdin.isatty():
            parser.error(f"Use an interactive terminal or configure {key_name}.")
        with warnings.catch_warnings():
            warnings.simplefilter("error", getpass.GetPassWarning)
            try:
                key = getpass.getpass(f"{key_name} (hidden, this run only): ").strip()
            except (getpass.GetPassWarning, EOFError, OSError):
                parser.error(f"Hidden key input unavailable. Configure {key_name}.")
        if not key or not key.isascii() or not key.isprintable():
            parser.error("Invalid API key input.")
    with httpx.Client(timeout=60, trust_env=False) as client:
        try:
            result = review(evidence, args.provider, client, allow_paid=args.allow_paid,
                            confirm_free_tier=args.confirm_free_tier, api_key=key)
        except ValueError:
            parser.error(f"Check the provider configuration and {key_name}.")
    print(result.model_dump_json(indent=2))
    return 0 if result.status == "accepted" else 1


if __name__ == "__main__":
    raise SystemExit(main())
