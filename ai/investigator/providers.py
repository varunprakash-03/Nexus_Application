"""Bounded investigations over normalized evidence. No model-provided query text."""
import json
import os
import re
from typing import Literal, get_args

import httpx
from pydantic import BaseModel, Field

Target = Literal["object-storage", "nexus-health", "backup-login"]
Reading = Literal["unknown", "healthy", "degraded", "unavailable", "recovering"]
Finding = Literal["object-storage", "nexus-health", "backup-login", "insufficient"]
WARNING = "Loki: Nexus reported a document object read failure."
SPAN = "Tempo: Nexus returned HTTP 503 in the same trace."
MODELS = {"gemini": "gemini-3.1-flash-lite", "openai": "gpt-4.1-mini", "ollama": "llama3.2:3b"}
GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/models/" + MODELS["gemini"] + ":generateContent"
URLS = {"openai": "https://api.openai.com/v1/chat/completions",
        "ollama": "http://127.0.0.1:11434/v1/chat/completions"}
MAX_TURNS = 3
OUTPUT_LIMIT = 256
INPUT_USD_PER_MILLION = 0.40
OUTPUT_USD_PER_MILLION = 1.60
REPLAY_BUDGET_USD = 0.01


def estimate(inputs, outputs):
    return (inputs * INPUT_USD_PER_MILLION + outputs * OUTPUT_USD_PER_MILLION) / 1_000_000


class Snapshot(BaseModel, extra="forbid"):
    target: Target
    baseline: dict[Target, Reading]
    current: dict[Target, Reading]
    warning: bool
    span: bool

    def supported(self):
        if (self.baseline.get(self.target) == "healthy"
                and self.current.get(self.target) == "unavailable"
                and all(self.current.get(t) == "healthy" for t in get_args(Target) if t != self.target)):
            return self.target
        return "insufficient"


class Review(BaseModel):
    provider: Literal["ollama", "openai", "gemini"]
    model: str
    status: Literal["accepted", "unsupported", "unavailable"] = "unavailable"
    finding: Finding = "insufficient"
    tools: list[str] = Field(default_factory=list)
    requests: int = 0
    input_tokens: int = 0
    output_tokens: int = 0
    usage_complete: bool = True
    estimated_usd: float | None = None
    http_status: int | None = None

    def validate_finding(self, finding, snapshot):
        if finding in ("insufficient", snapshot.supported()):
            self.finding = finding
            self.status = "accepted"
        else:
            self.status = "unsupported"


class Diagnosis(BaseModel, extra="forbid"):
    finding: Finding


def gemini_review(snapshot, client, key, report):
    prompt = ("Identify the affected probe only if the target changed from healthy to unavailable "
              "and both other probes remain healthy. Otherwise return insufficient. Warning and "
              "span flags are supporting evidence only. Observations: " + snapshot.model_dump_json())
    body = {"contents": [{"role": "user", "parts": [{"text": prompt}]}],
            "generationConfig": {"responseMimeType": "application/json",
                                 "responseJsonSchema": Diagnosis.model_json_schema(),
                                 "maxOutputTokens": OUTPUT_LIMIT}}
    report.requests = 1
    report.usage_complete = False
    try:
        response = client.post(GEMINI_URL, json=body, headers={"x-goog-api-key": key},
                               follow_redirects=False)
        report.http_status = response.status_code
        response.raise_for_status()
        data = response.json()
        usage = data.get("usageMetadata", {})
        inputs, total = usage.get("promptTokenCount"), usage.get("totalTokenCount")
        if type(inputs) is int and type(total) is int and 0 <= inputs <= total:
            report.input_tokens = inputs
            report.output_tokens = total - inputs
            report.usage_complete = True
        candidate, = data["candidates"]
        if candidate["finishReason"] == "STOP":
            answer, = [p["text"] for p in candidate["content"]["parts"] if not p.get("thought")]
            report.validate_finding(Diagnosis.model_validate_json(answer).finding, snapshot)
    except (httpx.HTTPError, ValueError, KeyError, TypeError, AttributeError):
        pass
    return report


def tool(name, description, properties=None):
    return {"type": "function", "function": {
        "name": name, "description": description,
        "parameters": {"type": "object", "properties": properties or {},
                       "additionalProperties": False, "required": list(properties or {})}}}


TOOLS = {
    "compare_probes": tool("compare_probes", "Read prior and current status for the three probes."),
    "check_download": tool("check_download", "Check for matching object-read warning and Nexus HTTP 503."),
    "diagnose": tool("diagnose", "Submit the affected probe or abstain.",
                     {"finding": {"type": "string", "enum": list(get_args(Finding))}}),
}
POLICY = (
    "Use exactly one tool per turn. Compare probes before diagnosing. Optionally check download "
    "evidence. Diagnose the incident target only if it changed from healthy to unavailable and "
    "both other probes are currently healthy. Otherwise submit insufficient. Never infer a deeper cause."
)


def review(snapshot: Snapshot, provider: str, client: httpx.Client, *, allow_paid=False,
           confirm_free_tier=False, api_key=None) -> Review:
    report = Review(provider=provider, model=MODELS[provider])
    if provider == "gemini":
        key = api_key or os.getenv("GEMINI_API_KEY")
        if not confirm_free_tier or allow_paid or not key:
            raise ValueError("Confirm Free Tier and supply a Gemini key.")
        return gemini_review(snapshot, client, key, report)
    headers = {}
    if provider == "openai":
        key = api_key or os.getenv("OPENAI_API_KEY")
        if not allow_paid or not key:
            raise ValueError("OpenAI requires explicit paid consent and an API key.")
        headers["Authorization"] = "Bearer " + key

    available = {
        "compare_probes": {"baseline": snapshot.baseline, "current": snapshot.current},
        "check_download": {"object_read_warning_observed": snapshot.warning,
                           "matching_503_observed": snapshot.span},
    }
    messages = [{"role": "system", "content": POLICY},
                {"role": "user", "content": "Incident target: " + snapshot.target}]
    try:
        for _ in range(MAX_TURNS):
            choices = list(available)
            if "compare_probes" in report.tools:
                choices.append("diagnose")
            body = {"model": report.model, "messages": messages, "temperature": 0,
                    "tools": [TOOLS[name] for name in choices], "max_completion_tokens": OUTPUT_LIMIT}
            if provider == "openai":
                body.update(store=False, parallel_tool_calls=False, tool_choice="required")
                # Reserve a conservative input estimate plus output before each request.
                reserve = len(json.dumps(body).encode()) + 512
                if estimate(report.input_tokens + reserve,
                            report.output_tokens + OUTPUT_LIMIT) > REPLAY_BUDGET_USD:
                    break
            report.requests += 1
            report.usage_complete = False
            response = client.post(URLS[provider], headers=headers, json=body, follow_redirects=False)
            response.raise_for_status()
            data = response.json()
            usage = data["usage"]
            for field in ("prompt_tokens", "completion_tokens"):
                if type(usage[field]) is not int or usage[field] < 0:
                    raise ValueError
            report.input_tokens += usage["prompt_tokens"]
            report.output_tokens += usage["completion_tokens"]
            report.usage_complete = True
            if provider == "openai":
                report.estimated_usd = estimate(report.input_tokens, report.output_tokens)

            call, = data["choices"][0]["message"]["tool_calls"]
            name = call["function"]["name"]
            if name not in choices or call["type"] != "function":
                break
            arguments = json.loads(call["function"]["arguments"])
            if name == "diagnose":
                finding = arguments["finding"]
                if set(arguments) != {"finding"} or finding not in get_args(Finding):
                    break
                report.tools.append(name)
                report.validate_finding(finding, snapshot)
                break
            if arguments != {} or not re.fullmatch(r"[A-Za-z0-9_-]{1,80}", call["id"]):
                break
            report.tools.append(name)
            # Reconstruct the call so model text cannot become a new instruction.
            messages.extend([
                {"role": "assistant", "tool_calls": [{"type": "function", "id": call["id"],
                 "function": {"name": name, "arguments": "{}"}}]},
                {"role": "tool", "tool_call_id": call["id"], "content": json.dumps(available.pop(name))},
            ])
    except (httpx.HTTPError, ValueError, KeyError, TypeError, IndexError, AttributeError):
        # Keep the deterministic report. Never copy provider errors into evidence.
        pass
    return report
