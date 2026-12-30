import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";

const warmups = 5;
const samples = 50;
const concurrency = Number(process.argv[5] ?? 1);
assert.ok(Number.isInteger(concurrency) && concurrency >= 1 && concurrency <= 8);

async function measure(clients, path, expected) {
  const times = [];
  async function download(client, timed) {
    const start = performance.now();
    const response = await client.get(path, { maxRedirects: 0 });
    try {
      const bytes = await response.body();
      const ms = performance.now() - start;
      assert.equal(response.status(), 200);
      assert.ok(bytes.equals(expected), "Download differed from the uploaded fixture");
      if (timed) times.push(ms);
    } finally {
      await response.dispose();
    }
  }
  async function batch(count, timed) {
    await Promise.all(clients.map(async client => {
      for (let i = 0; i < count; i++) await download(client, timed);
    }));
  }
  await batch(warmups, false);
  const start = performance.now();
  await batch(samples, true);
  const duration = performance.now() - start;
  assert.equal(times.length, concurrency * samples);
  const sorted = times.toSorted((a, b) => a - b);
  const percentile = p => Number(sorted[Math.ceil(p * times.length) - 1].toFixed(2));
  return { verified: times.length, downloadsPerSecond: Number((1000 * times.length / duration).toFixed(1)),
    p50Ms: percentile(0.5), p95Ms: percentile(0.95),
    samplesMs: times.map(ms => Number(ms.toFixed(3))) };
}

export async function portfolioDrill({ compose, endpoint, until, api, get, env, browser }) {
  compose("up", "-d", "--wait", "nexus", "backup");
  const primary = endpoint("nexus", 18080);
  const replica = endpoint("backup", 18083);
  const anonymous = await api(primary);
  const guest = await api(replica);
  await until("Nexus", async () => (await anonymous.get("/actuator/health")).ok());
  await until("backup", async () => (await guest.get("/login")).ok());
  const checks = {};
  function check(label, ok) {
    assert.ok(ok, label);
    checks[label] = true;
  }
  const csrf = async client => ({ "X-CSRF-TOKEN": (await get(client, "/api/csrf")).token });
  async function login(username, password) {
    const client = await api(primary);
    const response = await client.post("/api/login", {
      form: { username, password }, headers: await csrf(client),
    });
    assert.equal(response.status(), 204);
    return client;
  }
  const employee = await login("employee", env.LAB_EMPLOYEE);
  const manager = await login("manager", env.LAB_MANAGER);
  async function backupLogin() {
    const page = await browser.newPage({ baseURL: replica });
    await page.goto("/login");
    await page.fill('[name="username"]', "employee");
    await page.fill('[name="password"]', env.LAB_EMPLOYEE);
    await page.locator('button[type="submit"]').click();
    await page.locator("#request").waitFor();
    return page.request;
  }
  const backup = await backupLogin();
  const documents = "/api/documents";
  const catalog = "/api/backup";
  const sharedBytes = Buffer.alloc(65536, " ");
  sharedBytes.write("Fictional policy. Employees receive 18 days of annual leave.");
  const marker = "private" + randomUUID().replaceAll("-", "");
  async function upload(visibility, buffer) {
    const response = await employee.post(documents + "?visibility=" + visibility, {
      headers: { ...await csrf(employee), "Idempotency-Key": randomUUID() },
      multipart: { file: { name: visibility + ".txt", mimeType: "text/plain", buffer } },
    });
    assert.equal(response.status(), 201);
    return (await response.json()).id;
  }
  const hidden = await upload("PRIVATE", Buffer.from(marker));
  const shared = await upload("PUBLIC", sharedBytes);
  const privatePath = documents + "/" + hidden;
  const primaryPath = documents + "/" + shared + "/download";
  const copyPath = id => catalog + "/" + id + "/1/download";
  await until("shared snapshot", async () => {
    const snapshot = await get(backup, catalog);
    return snapshot.status === "SYNCED" && snapshot.documents.some(d => d.id === shared);
  });
  console.log("Checking document permissions, recovery controls and fallback search");
  check("anonymousPrimaryDenied", (await anonymous.get(primaryPath)).status() === 401);
  check("anonymousBackupDenied", (await guest.get(copyPath(shared))).status() === 401);
  check("ownerCanReadPrivate", (await (await employee.get(privatePath + "/download")).text()) === marker);
  check("managerCanReadShared", (await (await manager.get(primaryPath)).body()).equals(sharedBytes));
  for (const [label, path] of Object.entries({
    metadata: "", download: "/download", history: "/versions", revision: "/versions/1/download",
  })) {
    check("privateDenied_" + label, (await manager.get(privatePath + path)).status() === 404);
  }
  check("privateAbsentFromManagerList", !(await get(manager, documents)).some(d => d.id === hidden));
  check("csrfRequired", (await employee.post("/api/leave", { data: {} })).status() === 403);
  check("employeeSessionCannotReplay", (await employee.post("/api/recovery/leave", {
    headers: await csrf(employee), data: {},
  })).status() === 403);
  const managerBackup = await api(replica, "manager", env.LAB_MANAGER);
  check("managerInboxDenied", (await managerBackup.get(catalog + "/leave")).status() === 403);
  const snapshot = await get(backup, catalog);
  check("onlySharedCopied", snapshot.documents.length === 1 && snapshot.documents[0].id === shared);
  check("privateBackupDenied", (await backup.get(copyPath(hidden))).status() === 404);
  const matches = await get(backup, catalog + "/passages?q=annual");
  check("sharedPassageFound", matches.documents[0]?.id === shared);
  check("privatePassageAbsent", !(await get(backup, catalog + "/passages?q=" + marker)).documents.length);
  const question = await get(backup, catalog + "/questions?q=" + marker);
  check("privateAnswerAbsent", !question.snapshot.documents.length && !question.answer?.text);
  console.log("Measuring authenticated primary and backup downloads");
  const primaryClients = [employee], backupClients = [backup];
  for (let client = 1; client < concurrency; client++) {
    primaryClients.push(await login("employee", env.LAB_EMPLOYEE));
    backupClients.push(await backupLogin());
  }
  const healthyPrimary = await measure(primaryClients, primaryPath, sharedBytes);
  const healthyBackup = await measure(backupClients, copyPath(shared), sharedBytes);
  console.log("Stopping isolated Nexus and measuring backup downloads");
  compose("stop", "-t", "10", "nexus");
  assert.equal(compose("ps", "--status", "running", "--services", "nexus"), "");
  const offlineBackup = await measure(backupClients, copyPath(shared), sharedBytes);
  check("privateBackupDeniedDuringOutage", (await backup.get(copyPath(hidden))).status() === 404);
  check("guestDeniedDuringOutage", (await guest.get(copyPath(shared))).status() === 401);
  compose("start", "nexus");
  const restarted = await api(endpoint("nexus", 18080));
  await until("Nexus restart", async () => (await restarted.get("/actuator/health")).ok());
  return { checks, bytes: sharedBytes.length, warmups, samples, concurrency,
    healthyPrimary, healthyBackup, offlineBackup };
}
