# Phase 3 cache policy replay

Measured on the local Java 21 implementation with deterministic synthetic traces. These are snapshot selection results. No production traffic, network timings or storage throughput were measured.

## Reproduce

From the repository root with the Maven cache populated, run this independent test. It does not require running containers.

```powershell
Push-Location services/document-service/document-service
.\mvnw.cmd -o -B -ntp -f ../../../platform/continuity-service/pom.xml -Dtest=PolicyBenchmarkTests test
Pop-Location
```

The [test](../platform/continuity-service/src/test/java/com/chaosmind/continuity/PolicyBenchmarkTests.java) prints one RESULT row per combination. The catalog seed is 318 and traffic seed is 417. Each scenario uses 120 files (108 shared), sizes from 128 KiB to 2 MiB, 7 training days and 35 scored days with 500 authorized requests per day. A subset changes frequently. The hot set covers 15 indices and gets 80% of draws before filtering private documents. It stays fixed or moves by 20 indices each week. Daily selection sees current revisions and past reads only. The 17,500 future reads per scenario never affect their own day's selection.

## Results

| Demand | Policy | Request hits % | Critical availability % | Mean MiB | Synced MiB |
|---|---|---:|---:|---:|---:|
| stable | ADAPTIVE | 61.06 | 100.00 | 19.94 | 103.88 |
| stable | LRU | 79.35 | 17.14 | 20.00 | 364.13 |
| stable | LFU | 83.70 | 11.75 | 20.00 | 126.50 |
| stable | CRITICAL_LRU | 52.66 | 100.00 | 20.00 | 236.75 |
| stable | CRITICAL_LFU | 64.83 | 100.00 | 20.00 | 110.63 |
| stable | STATIC_CRITICAL | 7.51 | 100.00 | 12.13 | 66.75 |
| stable | FULL | 100.00 | 100.00 | 106.25 | 595.50 |
| rotating | ADAPTIVE | 34.08 | 100.00 | 20.00 | 100.25 |
| rotating | LRU | 69.83 | 17.46 | 20.00 | 391.38 |
| rotating | LFU | 13.10 | 20.95 | 20.00 | 120.63 |
| rotating | CRITICAL_LRU | 49.17 | 100.00 | 20.00 | 241.75 |
| rotating | CRITICAL_LFU | 9.60 | 100.00 | 20.00 | 127.88 |
| rotating | STATIC_CRITICAL | 7.87 | 100.00 | 12.13 | 66.75 |
| rotating | FULL | 100.00 | 100.00 | 106.25 | 595.50 |

Hits count requests covered by the frozen snapshot. Critical availability counts cached eligible critical document-days divided by eligible critical document-days. Mean MiB measures file content. Synced MiB counts an initial cold fill plus newly selected or changed revisions, excluding protocol overhead and retries. The budget is 20 MiB except for FULL, an unconstrained upper bound. LRU ranks by last read and LFU by cumulative reads at each snapshot. Neither refills on an outage miss. CRITICAL variants reserve space for critical files first. STATIC_CRITICAL includes only those files.

## Interpretation

Critical files fit in 12.125 MiB on this trace. This explains why reservation helps coverage but leaves much less space for frequently requested files. Critical-first LFU gave the highest stable hit rate among bounded strategies with complete critical coverage. Critical-first LRU led that group under rotating demand. Adaptive transferred fewer bytes than either in both scenarios. Its cumulative counts respond slowly to changing demand. Test a decaying frequency signal on fresh seeds before changing the weights. The critical assignments, sizes and access patterns here cover only one synthetic catalog. No guarantee of complete critical coverage holds when critical content exceeds the budget.
