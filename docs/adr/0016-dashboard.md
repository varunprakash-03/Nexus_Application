# 0016 · Local operations dashboard

Serve a dedicated React build from the dashboard's loopback FastAPI process on 18088. Use the existing investigator environment, a separate npm lockfile and fixed upstream addresses. This keeps the employee portal independent. The dashboard queries archive data on 18087 and current Nexus probes on 18085. Additional apps use the HTTP registry. The operator controls remain separate from the read-only MCP server.

## Interpreting the display

The selected application scopes the overview. The source filter applies to archived incidents and investigations. Live probe readings and open development incidents remain visible independently. Missing and stale readings are explicit. Pausing automatic refresh holds the snapshot as of the displayed update. It does not pause a monitor.

The chart groups detections between the earliest and latest loaded incidents. Mean recovery covers resolved events only, measured from detection until resolution. This includes deliberate lab downtime and excludes the time between first failure and detection. The source filter helps separate exercises from development observations. Times use the browser's time zone. Archive reads stop at 1,000 incidents and 1,000 reports per application. Records can change across pages while the collector runs.

The AI activity view sums recorded input and output tokens from archived reviews, including operator-supplied receipts. It displays the tool names in those reviews. This is a partial activity record. It cannot measure account billing, remaining provider quota or independent MCP client activity. The dashboard never runs a model or receives a provider key.

## Controls

Only the local operator launcher registers a new application. The dashboard can pause or resume an existing non-Nexus HTTP monitor after user confirmation. It checks the browser origin, host and action header and uses the existing database transition. These browser protections do not authenticate local processes. Keep this demonstration on a trusted local machine. No dashboard route can register an arbitrary endpoint, inject a failure, pause the Java detector or invoke a model.

## Interview practice

- Why could a healthy live reading and an unavailable historical reading both be correct?
- What does averaging recovery time across controlled and uncontrolled incidents obscure?
- How would you replace local browser checks with operator authorization before shared use?
