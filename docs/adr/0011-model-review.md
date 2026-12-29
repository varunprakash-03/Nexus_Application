# 0011 · Optional model review of a fixed incident snapshot

The original rules remain the primary assessment. Run an independent, constrained review against the same readings. This avoids changing inputs between calls while a service recovers. An accepted finding identifies an affected probe or abstains. It cannot prove a root cause or authorize a repair.

## Boundary

Only the incident target, allowlisted probe names and states, and two evidence flags can enter a prompt. The fixed warning and 503 strings become booleans. A false flag may mean missing telemetry. Treat the saved file as untrusted even if its format validates. Reading a saved result cannot authenticate its origin.

Default Gemini review receives one normalized snapshot and returns a schema-constrained finding. [ADR 0014](0014-gemini-mcp.md) describes optional tool selection. Ollama can choose between compare_probes and check_download and then submit one finding. The rules reject conflicting conclusions. The review is separate from the original report. Unsupported findings, malformed replies and unavailable services never trigger a different provider or a repair.

## Provider access

The default replay uses one [Gemini 3.1 Flash-Lite](https://ai.google.dev/gemini-api/docs/models/gemini-3.1-flash-lite#pricing) request. Check [project billing](https://ai.google.dev/gemini-api/docs/billing) before confirming the free tier. The flag is an operator assertion. The client cannot enforce the project's billing tier. Use fictional evidence only and never retry automatically.

Alternative providers

- [Ollama compatibility](https://docs.ollama.com/api/openai-compatibility) uses loopback and [llama3.2:3b](https://ollama.com/library/llama3.2:3b). Use a local model in a trusted development environment. The server opt-in can consume local resources on each investigation.
- Paid OpenAI review has been disabled. Historical provider labels remain readable.

## Interview practice

Why reserve the next request's estimated cost before making it? Why can agreement between a rule and a model still produce a wrong diagnosis?
