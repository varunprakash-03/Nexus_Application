import { chromium, request } from "@playwright/test";
import { execFileSync, spawnSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import { mkdirSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { setTimeout as wait } from "node:timers/promises";
import assert from "node:assert/strict";
import { saveReport } from "./investigation-report.mjs";
import { recoveryDrill } from "./recovery-drill.mjs";
import { portfolioDrill } from "./portfolio-drill.mjs";

// No caller-supplied project, database or endpoint can be targeted.
const project = "cm-lab-" + randomUUID();
const scenario = process.argv[2]?.toLowerCase() ?? "database";
const storage = scenario === "storage";
const telemetry = process.argv[3] === "True";
const applicationDrill = { recovery: recoveryDrill, portfolio: portfolioDrill }[scenario];
const victim = { storage: "objects", database: "primary", monitoring: "detector", recovery: "nexus", portfolio: "nexus" }[scenario];
assert.equal(typeof victim, "string", "Unknown lab scenario");
const affected = storage ? "object-storage" : "nexus-health";
const overlay = applicationDrill ? ["-f", "recovery.yaml"] : telemetry ? ["-f", "telemetry.yaml"] : [];
const cwd = fileURLToPath(
  new URL("../../../infrastructure/lab/", import.meta.url),
);
const output = fileURLToPath(
  new URL("../test-results/" + project + "/", import.meta.url),
);
mkdirSync(output, { recursive: true });
const env = { ...process.env };
for (const key of [
  "EMPLOYEE",
  "MANAGER",
  "PRIMARY",
  "BACKUP",
  "STORAGE",
  "GRAFANA",
  "RECOVERY",
]) {
  env["LAB_" + key] = randomUUID();
}
function compose(...args) {
  return execFileSync(
    "docker",
    ["compose", "-p", project, "-f", "compose.yaml", ...overlay, ...args],
    {
      cwd,
      env,
      encoding: "utf8",
      stdio: ["ignore", "pipe", "inherit"],
      timeout: 180000,
    },
  ).trim();
}
function endpoint(service, port) {
  const address = compose("port", service, String(port));
  assert.match(address, /^127\.0\.0\.1:\d+$/);
  return "http://" + address;
}
async function until(label, check, timeout = telemetry ? 120000 : 60000) {
  const deadline = performance.now() + timeout;
  while (performance.now() < deadline) {
    try {
      const result = await check();
      if (result) return result;
    } catch (error) {
      if (!/ECONN|socket hang up|Timeout|timed out/.test(error.message))
        throw error;
    }
    await wait(500);
  }
  throw Error("Timed out waiting for " + label);
}
const contexts = [];
async function api(baseURL, username, password) {
  const ctx = await request.newContext({
    baseURL,
    timeout: 5000,
    extraHTTPHeaders: {
      Accept: "application/json",
      ...(username
        ? {
            Authorization:
              "Basic " +
              Buffer.from(username + ":" + password).toString("base64"),
          }
        : {}),
    },
  });
  contexts.push(ctx);
  return ctx;
}
async function get(ctx, path) {
  const r = await ctx.get(path);
  assert.equal(r.status(), 200, path + " returned " + r.status());
  return r.json();
}
const result = { project, victim, telemetry };
const elapsed = (start) => Math.round(performance.now() - start);
let browser;
async function monitoringDrill({ page, grafana, nexus, backup, shared, contents, download }) {
  const query = async (expr) => {
    const response = await page.request.get(
      grafana + "/api/datasources/proxy/uid/chaosmind-prom/api/v1/query",
      { params: { query: expr } },
    );
    assert.equal(response.status(), 200, "Prometheus query failed");
    const body = await response.json();
    assert.equal(body.status, "success");
    return body.data.result;
  };
  const targets = ["backup-login", "nexus-health", "object-storage"];
  const observe = async (stage, up) => {
    await until("Prometheus " + stage, async () => {
      const scrape = await query('up{job="incident-detector"}');
      if (scrape.length !== 1 || Number(scrape[0].value[1]) !== up) return false;
      const probes = await query('chaosmind_probe_state{job="incident-detector"}');
      if (!up) return probes.length === 0;
      return probes.length === targets.length && targets.every((name) =>
        probes.some((p) => p.metric.target === name && p.value[1] === "1"));
    });
    await until("Grafana " + stage, async () => {
      const cards = (await page.locator("body").innerText()).split("Service state history")[0];
      return cards.includes("Detector scrape\n" + (up ? "Up" : "Down")) &&
        ["Nexus health", "Object storage", "Backup sign-in"].every((title) =>
          cards.includes(title + "\n" + (up ? "Healthy" : "No data")));
    });
    await page.screenshot({ path: output + stage + ".png" });
  };

  await observe("baseline", 1);
  console.log("Stopping only the isolated detector");
  const stop = performance.now();
  compose("stop", "-t", "10", victim);
  await observe("outage", 0);
  result.lossVisibleMs = elapsed(stop);
  assert.equal((await get(nexus, "/actuator/health")).status, "UP");
  assert.equal((await get(nexus, "/api/health/storage")).status, "UP");
  for (const [client, path] of [
    [nexus, "/api/documents/" + shared.id + "/download"],
    [backup, download(shared.id)],
  ]) {
    const response = await client.get(path);
    assert.equal(response.status(), 200);
    assert.deepEqual(await response.body(), contents);
  }
  result.bothDownloadsMatched = true;
  console.log("Monitoring gap confirmed, restarting isolated detector");
  const restart = performance.now();
  compose("start", victim);
  await observe("recovery", 1);
  result.recoveryVisibleMs = elapsed(restart);
  // Docker may assign a different loopback port on restart.
  const restarted = await api(endpoint("detector", 18085));
  result.incidents = await get(restarted, "/api/incidents");
  assert.deepEqual(result.incidents, []);
}
async function run() {
  console.log("Starting isolated stack", project);
  if (applicationDrill) {
    browser = await chromium.launch({ channel: "chrome" });
    result[scenario === "recovery" ? "leave" : "evaluation"] =
      await applicationDrill({compose, endpoint, until, api, get, env, browser, output});
    return;
  }
  compose("up", "-d", "--wait", "nexus", "backup", "grafana", "prometheus");
  const nexus = await api(endpoint("nexus", 18080));
  const backup = await api(
    endpoint("backup", 18083),
    "employee",
    env.LAB_EMPLOYEE,
  );
  const grafana = endpoint("grafana", 3000);
  await until("Nexus", async () => (await nexus.get("/actuator/health")).ok());
  await until("backup", async () => (await backup.get("/api/backup")).ok());
  compose("up", "-d", "--wait", "detector");
  const detector = await api(endpoint("detector", 18085));
  const status = () => get(detector, "/api/status");
  const incidents = () => get(detector, "/api/incidents");
  await until("all targets healthy", async () => {
    const res = await detector.get("/api/status");
    if (!res.ok()) return false;
    const targets = await res.json();
    return targets.length === 3 && targets.every((t) => t.state === "HEALTHY");
  });
  assert.equal((await incidents()).length, 0);
  const csrf = async () => ({
    "X-CSRF-TOKEN": (await get(nexus, "/api/csrf")).token,
  });
  const login = await nexus.post("/api/login", {
    headers: await csrf(),
    form: { username: "employee", password: env.LAB_EMPLOYEE },
  });
  assert.equal(login.status(), 204);
  const contents = Buffer.from(
    "Fictional Nexus recovery handbook | " + project,
  );
  async function upload(visibility) {
    const response = await nexus.post(
      "/api/documents?visibility=" + visibility,
      {
        headers: { ...(await csrf()), "Idempotency-Key": randomUUID() },
        multipart: {
          file: {
            name: visibility + ".txt",
            mimeType: "text/plain",
            buffer:
              visibility === "PUBLIC"
                ? contents
                : Buffer.from("Private fixture"),
          },
        },
      },
    );
    assert.equal(response.status(), 201);
    return response.json();
  }
  const restricted = await upload("PRIVATE");
  const shared = await upload("PUBLIC");
  const snapshot = () => get(backup, "/api/backup");
  await until("verified shared snapshot", async () => {
    const s = await snapshot();
    return (
      s.status === "SYNCED" &&
      s.documents.length === 1 &&
      s.documents[0].id === shared.id
    );
  });
  const download = (id) => "/api/backup/" + id + "/1/download";
  assert.deepEqual(
    await (await backup.get(download(shared.id))).body(),
    contents,
  );
  browser = await chromium.launch({ channel: "chrome" });
  const page = await browser.newPage({
    viewport: { width: 1440, height: 1180 },
  });
  await page.goto(grafana + "/login");
  await page.locator("input[name=user]").fill("admin");
  await page.locator("input[type=password]").fill(env.LAB_GRAFANA);
  await page.locator("button[type=submit]").first().click();
  await page.waitForURL((u) => !u.pathname.startsWith("/login"));
  await page.goto(
    grafana + "/d/chaosmind/overview?from=now-2m&to=now&refresh=5s",
  );
  if (scenario === "monitoring") {
    return monitoringDrill({ page, grafana, nexus, backup, shared, contents, download });
  }
  const dashboards = async (state, stage) => {
    await until(
      "Grafana " + stage,
      async () => {
        const visible = await page.locator("body").innerText();
        const cards = visible.split("Service state history")[0];
        return (
          cards.includes("Nexus health\n" + (storage ? "Healthy" : state)) &&
          cards.includes("Object storage\n" + (storage ? state : "Healthy")) &&
          cards.includes("Backup sign-in\nHealthy")
        );
      },
      40000,
    );
    // Timeline range queries lag the instant cards by a scrape and refresh.
    if (stage !== "baseline") {
      await until(
        "incident history visible",
        async () =>
          (await page.locator("body").innerText())
            .split("Confirmed incidents")
            .at(-1)
            .includes("Open"),
        20000,
      );
      await wait(6000);
    }
    await page.screenshot({ path: output + stage + ".png" });
  };
  await dashboards("Healthy", "baseline");
  console.log(
    "All targets healthy, shared copy verified. Stopping lab " + victim,
  );
  const stop = performance.now();
  compose("stop", "-t", "10", victim);
  const health = await nexus.get("/actuator/health");
  result.primaryHttp = health.status();
  assert.equal(health.status(), storage ? 200 : 503);
  result.bucketHttp = (await nexus.get("/api/health/storage")).status();
  assert.equal(result.bucketHttp, storage ? 503 : 200);
  if (storage) {
    const metadata = await get(nexus, "/api/documents/" + shared.id);
    assert.equal(metadata.id, shared.id);
    assert.equal((await get(nexus, "/api/me")).username, "employee");
    result.metadataAndProfileAvailable = true;
  }
  const traceId = randomUUID().replaceAll("-", "");
  const parent = randomUUID().replaceAll("-", "").slice(0, 16);
  result.primaryDownloadHttp = (
    await nexus.get("/api/documents/" + shared.id + "/download", {
      timeout: 20000,
      headers: telemetry ? { traceparent: `00-${traceId}-${parent}-01` } : {},
    })
  ).status();
  assert.equal(result.primaryDownloadHttp, 503);
  const incident = await until(affected + " incident", async () => {
    const targets = await status();
    assert.ok(targets.filter(t => t.target !== affected).every(t => t.state === "HEALTHY"));
    return targets.find((t) => t.target === affected).active;
  });
  result.detectionMs = elapsed(stop);
  result.incidentId = incident.id;
  const stale = await until("snapshot state", async () => {
    const s = await snapshot();
    return s.status === (storage ? "SYNCED" : "SOURCE_UNAVAILABLE") && s;
  });
  assert.equal(stale.expired, false);
  assert.deepEqual(
    stale.documents.map((d) => d.id),
    [shared.id],
  );
  const startDownload = performance.now();
  const copy = await backup.get(download(shared.id));
  result.downloadMs = elapsed(startDownload);
  assert.equal(copy.status(), 200);
  assert.deepEqual(await copy.body(), contents);
  result.sharedBytesMatched = true;
  result.privateHttp = (await backup.get(download(restricted.id))).status();
  assert.equal(result.privateHttp, 404);
  await dashboards("Unavailable", "outage");
  if (telemetry) {
    const proxy = grafana + "/api/datasources/proxy/uid/";
    const query = `{service_name="nexus"} |= "Document object read failed" | trace_id="${traceId}"`;
    await until("correlated Loki log", async () => {
      const response = await page.request.get(proxy + "loki/loki/api/v1/query_range", {
        params: { query },
      });
      return response.ok() && (await response.json()).data.result.length > 0;
    }, 45000);
    await until("Tempo trace with HTTP 503", async () => {
      const response = await page.request.get(proxy + "tempo/api/traces/" + traceId, {
        headers: { Accept: "application/json" },
      });
      return response.ok() && /"http\.response\.status_code"[^}]*503/.test(await response.text());
    }, 45000);
    result.correlatedTraceId = traceId;
    if (process.argv[4] === "True") {
      const cookies = await page.context().cookies(grafana);
      const child = spawnSync(".venv/Scripts/python.exe", ["lab.py"], {
        cwd: fileURLToPath(new URL("../../../ai/investigator/", import.meta.url)),
        encoding: "utf8",
        timeout: 30000,
        input: JSON.stringify({
          grafana, detector: endpoint("detector", 18085), incident: incident.id,
          trace: traceId, cookie: cookies.map(c => c.name + "=" + c.value).join("; "),
        }),
      });
      assert.equal(child.status, 0, "Investigator HTTP check failed");
      const report = JSON.parse(child.stdout);
      console.log("Evidence sources", report.evidence, report.limitations);
      assert.equal(report.assessment, "Nexus lost bucket access.");
      assert.ok(report.evidence.some(e => e.startsWith("Loki:")));
      assert.ok(report.evidence.some(e => e.startsWith("Tempo:")));
      result.investigation = report;
    }
  }
  console.log(
    "Outage confirmed in Grafana, backup verified. Restarting lab " + victim,
  );
  const restart = performance.now();
  compose("start", victim);
  await until("original incident resolved", async () => {
    const events = await incidents();
    assert.equal(events.length, 1);
    assert.equal(events[0].id, incident.id);
    return events[0].resolved;
  });
  result.recoveryMs = elapsed(restart);
  assert.ok((await status()).every((t) => t.state === "HEALTHY"));
  await until(
    "resumed synchronization",
    async () => (await snapshot()).status === "SYNCED",
  );
  assert.deepEqual(
    await (await nexus.get("/api/documents/" + shared.id + "/download")).body(),
    contents,
  );
  await dashboards("Healthy", "recovery");
  result.incidents = await incidents();
  assert.equal(result.incidents.length, 1);
}
try {
  await run();
  writeFileSync(output + (applicationDrill ? scenario + ".json" : "result.json"), JSON.stringify(result, null, 2));
  if (result.investigation) saveReport(output, result);
  console.log(JSON.stringify(result, null, 2));
  console.log("Evidence:", output);
} catch (error) {
  console.error(
    error.message
      .split("\n")[0]
      .replaceAll(env.LAB_EMPLOYEE, "[redacted]")
      .replaceAll(env.LAB_MANAGER, "[redacted]")
      .replaceAll(env.LAB_RECOVERY, "[redacted]")
      .replaceAll(env.LAB_GRAFANA, "[redacted]"),
  );
  process.exitCode = 1;
} finally {
  try {
    if (browser) await browser.close();
    await Promise.all(contexts.map((ctx) => ctx.dispose()));
  } finally {
    compose("down", "--volumes", "--timeout", "5");
  }
}
