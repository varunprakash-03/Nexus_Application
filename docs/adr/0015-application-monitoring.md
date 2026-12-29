# 0015 · Application-specific monitoring on a trusted local host

## Scope

Keep the Java detector, lab imports and Gemini workflows assigned to nexus. Its state appears as external because the Java detector owns its checks. A local operator can register an additional fictional service with one HTTP status endpoint. The API and MCP offer read access to this registry, without registration or destination selection by an agent. An application name is a partition key. All local clients are trusted to read every application. This does not implement tenant authorization.

## Registry and sampling

Registration persists in the history database. Names use up to 32 lowercase ASCII letters, digits and hyphens, starting with a letter. The name nexus is reserved. Only register a health route you control. Requests always go to 127.0.0.1 on the registered port, in the range 1024–65535. Path segments allow ASCII letters, digits, hyphens and underscores. A single name and endpoint pair cannot be reused. There is no DNS lookup of an operator-supplied host, query string, ambient proxy, cookie, API key or redirect following. The probe reads HTTP status and discards response content.

The history service schedules a batch every five seconds after completion. Each probe has a two-second deadline with up to eight checks running concurrently. Three consecutive 5xx responses or connectivity failures open one incident. Three consecutive 2xx responses resolve it. Other statuses interrupt both streaks without resolving an incident. A sample gap over 20 seconds resets streaks and the comparison baseline. A database row lock serializes updates and a partial unique index prevents two concurrent open incidents for one HTTP probe.

Pause stops further scheduled checks, clears counters and preserves history. A check already in flight may finish. Resume starts fresh. An existing unresolved incident remains open until recovery is observed. Use the application state to distinguish an open historical record from a recent observation.

## Evidence

The migration assigns existing incidents to nexus. Reports and reviews inherit identity through their incident. Extra HTTP monitors save a structured report in the transaction that opens an incident. A missing fresh success yields an empty baseline, and MCP returns null for changed. The recorded signal describes the final failed check. The observation cannot distinguish an application failure from a network problem, identify a failing dependency or establish business availability.

Additional apps do not inherit Nexus dashboards, provider replay or log and trace mappings. Introducing those requires per-application mappings and evidence rules. The default Gemini client still selects only Nexus lab records. No model runs when an HTTP monitor detects an incident.

## Interview practice

- What could a 200 response hide if an application returns errors inside the body?
- Why keep a paused incident open until a probe confirms recovery?
- What authorization boundary would be required before sharing a registry across organizations?
