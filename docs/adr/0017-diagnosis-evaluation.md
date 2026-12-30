# 0017 · Evaluate affected probes offline

Run `.\investigator.ps1 -Evaluate`. The launcher syncs the locked Python environment. Scoring uses local files only. The output contains aggregate counts and fixed synthetic case names. Keep the ignored lab files local.

## Three separate questions

1. Does the production decision rule follow ADR 0010? Compare `Snapshot.supported()` against explicit expected answers. The alarm-only comparator always echoes the incident target. Ten cases require abstention even with a warning and 503. A wrong answer exits nonzero. These cases test the policy and deliberately overrepresent ambiguity.
2. Did the rule identify the affected probe in an actual lab outage? Read completed Nexus events from `frontend/employee-portal/test-results/cm-lab-*/result.json`. Map the injected victim independently of the alarm. An objects outage should affect object-storage and a primary database outage should affect nexus-health. Recompute the current rule on matching saved snapshots. Divide correct findings by reports and report coverage by labelled runs. Count missing labels, invalid or repeated incidents and detector controls separately. A control with incidents deserves inspection. One quiet control cannot estimate a false-positive rate.
3. What happened during previous Gemini reviews? Count matching review receipts for the configured model by receipt UUID and count distinct incident IDs separately. Include operator-transcribed and replay receipts with separate provenance counts. A correct result requires an accepted matching probe. Unsupported and unavailable attempts stay in the denominator. Their default finding cannot earn abstention credit. The token total includes recorded usage only. Check the incomplete usage count. Historical receipts are unauthenticated and cannot establish billing or raw model accuracy.

Archive totals are descriptive and never set an exit threshold. A healthy-service probe failure can have many causes. The benchmark measures probe attribution. Detection and recovery times cannot establish investigation latency.

## Next experiment

Reserve fresh incidents before tuning. Include separate storage, database, backup and inconclusive cases with known injections. Compare the same cases across rules and authorized model reviews, reporting failures, abstentions and elapsed investigation time. A logs-only model comparison remains open under the current restriction on raw logs. Keep hosted review separate and operator initiated under ADR 0014.

## Interview practice

- Why does replaying one incident twice provide less evidence than two independent outages?
- How can a model agree with a detector while both miss the injected fault?
