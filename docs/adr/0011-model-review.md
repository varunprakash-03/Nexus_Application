# 0011 · Optional model review of a fixed incident snapshot

The original rules remain the primary assessment. Run an independent, constrained review against the same readings. This avoids changing inputs between calls while a service recovers. An accepted finding identifies an affected probe or abstains. It cannot prove a root cause or authorize a repair.

## Boundary

Only the incident target, allowlisted probe names and states, and two evidence flags can enter a prompt. The fixed warning and 503 strings become booleans. A false flag may mean missing telemetry. Treat the saved file as untrusted even if its format validates. Reading a saved result cannot authenticate its origin.

Gemini receives one normalized snapshot and returns a schema-constrained finding. OpenAI and Ollama choose between compare_probes and check_download. Each tool can run once. The backend reconstructs the conversation from fixed schemas and validated call IDs. It discards free text and rejects extra arguments, repeated tools and multiple calls per turn. After comparing probes, these models may call diagnose with a single finding. The rules reject conflicting conclusions. The review is separate from the original report. Unsupported findings, malformed replies and unavailable services never trigger a different provider or a repair.

## Provider access

The default replay uses one [Gemini 3.1 Flash-Lite](https://ai.google.dev/gemini-api/docs/models/gemini-3.1-flash-lite#pricing) request. Check [project billing](https://ai.google.dev/gemini-api/docs/billing) before confirming the free tier. The flag is an operator assertion. The client cannot enforce the project's billing tier. Use fictional evidence only and never retry automatically.

Alternative providers

- [Ollama compatibility](https://docs.ollama.com/api/openai-compatibility) uses loopback and [llama3.2:3b](https://ollama.com/library/llama3.2:3b). Use a local model in a trusted development environment. The server opt-in can consume local resources on each investigation.
- [OpenAI tool calling](https://developers.openai.com/api/docs/guides/function-calling) uses the pinned API host with store disabled. Only operator replay with explicit paid consent can enable this path. Supply the key through the environment or a hidden one-time prompt. Offline preview bypasses key collection and the provider client. No HTTP route accepts provider configuration.
- Both use at most three completion requests and 256 output tokens per request. Redirects and automatic retries are disabled. Token totals are provider-reported. Missing usage halts review and marks the totals incomplete. OpenAI estimates use the [GPT-4.1 mini pricing reference](https://developers.openai.com/api/docs/models/gpt-4.1-mini) at $0.40 input and $1.60 output per million tokens. Before each turn reserve serialized request length in bytes plus 512 input tokens and the full output allowance. Stop if estimated spend would exceed $0.01 per replay. This estimate is neither an account limit nor a billing guarantee. Check current prices before enabling paid use.

## Interview practice

Why reserve the next request's estimated cost before making it? Why can agreement between a rule and a model still produce a wrong diagnosis?
