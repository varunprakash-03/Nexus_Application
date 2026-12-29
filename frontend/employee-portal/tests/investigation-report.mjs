// Keep the offline report usable after the disposable telemetry stores disappear.
import { writeFileSync } from "node:fs";

function escape(value) {
  return String(value).replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;");
}

export function saveReport(output, result) {
  const { investigation: report, incidents } = result;
  const rows = Object.entries(report.current).map(([target, state]) =>
    `<tr><th scope="row">${escape(target)}</th><td>${escape(report.baseline[target] ?? "unknown")}</td>
    <td class="${state === "healthy" ? "ok" : "alert"}">${escape(state)}</td></tr>`
  ).join("");
  const items = [...report.evidence, ...report.limitations].map(item => `<li>${escape(item)}</li>`).join("");
  writeFileSync(output + "investigation.html", `<!doctype html>
<html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src 'self' file:">
<title>ChaosMind · Incident investigation</title>
<style>
*{box-sizing:border-box} body{margin:0;background:#f2f6f4;color:#16382e;font:16px/1.55 'Segoe UI',sans-serif}
main{max-width:900px;margin:auto;padding:clamp(16px,4vw,42px)} header,footer{display:flex;flex-wrap:wrap;gap:8px 24px;justify-content:space-between}
header{font-weight:600;margin-bottom:24px} small,footer{color:#476358} small{font-weight:600;letter-spacing:.08em}
article{padding:clamp(16px,4vw,34px);background:white;border:1px solid #d4e3dc;border-radius:15px}
h1{font-size:clamp(26px,5vw,38px);line-height:1.15;margin:10px 0} h2{font-size:19px;margin:26px 0 10px}
p{margin:8px 0} table{border-collapse:collapse;width:100%;font-size:clamp(13px,2vw,16px)}th,td{padding:10px 4px;border-bottom:1px solid #deebe4;text-align:left;overflow-wrap:anywhere}
.alert{color:#ac351e;font-weight:700}.ok,a{color:#096646}ul{padding-left:20px}li{margin:5px 0}
code,footer{overflow-wrap:anywhere;font-size:13px} footer{margin-top:18px} nav{display:flex;flex-wrap:wrap;gap:20px}a{font-weight:600}
</style>
<main><header><span>ChaosMind / Investigations</span><span>Local lab · Mock analysis</span></header>
<article><small>ASSESSMENT DURING OUTAGE</small><h1>${escape(report.assessment)}</h1>
<p>${escape(report.next_check)}</p>
<h2>Probe comparison</h2>
<table><thead><tr><th>Target</th><th>Baseline</th><th>During outage</th></tr></thead><tbody>${rows}</tbody></table>
<h2>Evidence</h2><ul>${items}</ul><code>Trace · ${escape(report.trace_id)}</code>
<h2>Recovery</h2><p>The lab restarted storage. The detector marked the incident resolved at ${escape(incidents[0].resolved)}.</p>
<h2>Grafana screenshots</h2><nav><a href="baseline.png">Baseline</a><a href="outage.png">Outage</a><a href="recovery.png">Recovery</a></nav>
</article><footer><span>Incident · ${escape(report.incident.id)}</span><span>Detected · ${escape(report.incident.detected)}</span></footer></main></html>`);
}
