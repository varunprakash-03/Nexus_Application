# 0014 · Budgeted Gemini tool selection for one archived investigation

## Scope

The operator selects a saved lab result. Normal replay uses one Gemini request. Optional MCP replay uses at most two independent Gemini requests. Both require a key for a project the operator has verified as [Free Tier](https://ai.google.dev/gemini-api/docs/billing). The flag records this assertion for the invocation only. It cannot inspect billing or prevent a charge on a misconfigured paid project. No paid provider, quota escalation, retries or fallback. Tests use fake HTTP transports. Never submit real employee data.

## Protocol

1. The investigator client starts the local stdio process and verifies that the selected incident, project-derived investigation ID and read-only tools exist. This local lookup consumes no Gemini quota.
2. The first [Gemini function call](https://ai.google.dev/gemini-api/docs/function-calling) sees a target enum and two parameterless declarations. Only compare_baseline and get_investigation_report are allowed. Reject extra arguments, multiple calls and unexpected names. The operator controls the investigation ID.
3. Query the chosen MCP tool. Match the record IDs, lab origin and typed observations against the selected saved result. Never forward historical provider opinions, free-form text, tool descriptions from the server or identifiers to Gemini.
4. Submit a separate structured diagnosis request with the validated probe readings. The report path also includes two correlation flags. Sum usage across responses and check the finding against deterministic evidence rules. Archive the receipt with the tool name. A quota error ends the run. The read-only API cannot initiate this workflow.

The preview checks both evidence paths locally without a key. A simulation can test the transport and guardrails but cannot measure Gemini's ability to select the appropriate tool. The full six-tool server interface is available to trusted clients as described in ADR 0013.

## Interview practice

- Why bind the investigation ID in the client instead of asking the model for it?
- Why can a request cap limit quota consumption without guaranteeing that a project is free?
- How could an earlier diagnosis bias a model that is supposed to provide independent evidence?
